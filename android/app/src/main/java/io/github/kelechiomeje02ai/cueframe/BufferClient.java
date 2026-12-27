package io.github.kelechiomeje02ai.cueframe;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Optional Buffer Cloud client. It uses Buffer's public GraphQL API and its tus upload service:
 * https://developers.buffer.com/guides/hosting-media.html and
 * https://developers.buffer.com/guides/posts-and-scheduling.html.
 *
 * A video is uploaded before createPost so the scheduled post never depends on a local file or
 * a temporary link. Uploads over 48 MB use tus PATCH parts and resume after a dropped connection.
 * The API key is sent only in the Authorization header and is removed from any surfaced error.
 */
public final class BufferClient {
    static final String API = "https://api.buffer.com";
    static final String UPLOADS = "https://uploads.buffer.com/uploads";
    static final int CHUNK = 48 * 1024 * 1024;
    static final long MAX_VIDEO = 1024L * 1024L * 1024L;
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            // Retries are explicit for reads/uploads. Turning off OkHttp's transparent
            // retryOnConnectionFailure also prevents replaying a non-idempotent mutation body
            // after a stale pooled connection or a dropped HTTP/2 stream.
            .retryOnConnectionFailure(false)
            .build();
    private static final String POST_FIELDS =
            "id channelId status schedulingType dueAt sentAt externalLink error { message }";
    private static final String ORGANIZATIONS =
            "query Workspaces { account { organizations { id name } } }";
    private static final String CHANNELS =
            "query Profiles($org: OrganizationId!) { channels(input: {organizationId: $org}) { "
                    + "id name displayName service type isDisconnected isLocked isQueuePaused "
                    + "allowedActions } }";
    private static final String CREATE =
            "mutation Schedule($input: CreatePostInput!) { createPost(input: $input) { "
                    + "... on PostActionSuccess { post { " + POST_FIELDS + " } } "
                    + "... on MutationError { __typename message } } }";
    private static final String STATUS =
            "query Status($id: PostId!) { post(input: {id: $id}) { " + POST_FIELDS + " } }";
    private static final String DELETE =
            "mutation Cancel($id: PostId!) { deletePost(input: {id: $id}) { "
                    + "... on DeletePostSuccess { id } ... on MutationError { message } } }";

    public interface Progress {
        void onProgress(int percent);
    }

    public static class BufferException extends Exception {
        public BufferException(String message) { super(message); }
    }

    /** Buffer may have accepted a state-changing request; never retry this blindly. */
    public static final class BufferUncertain extends BufferException {
        public BufferUncertain(String message) { super(message); }
    }

    /** Buffer definitively reported that the requested object does not exist. */
    public static final class BufferNotFound extends BufferException {
        public BufferNotFound(String message) { super(message); }
    }

    public static final class Channel {
        public final String id;
        public final String name;
        public final String displayName;
        public final String organizationId;
        public final String workspace;
        public final String issue;

        Channel(String id, String name, String displayName, String organizationId,
                String workspace, String issue) {
            this.id = id;
            this.name = name == null ? "" : name;
            this.displayName = displayName == null ? "" : displayName;
            this.organizationId = organizationId;
            this.workspace = workspace == null ? "" : workspace;
            this.issue = issue == null ? "" : issue;
        }

        public JSONObject toJson() {
            JSONObject out = new JSONObject();
            try {
                out.put("id", id);
                out.put("name", name);
                out.put("displayName", displayName);
                out.put("organizationId", organizationId);
                out.put("workspace", workspace);
                out.put("issue", issue);
            } catch (JSONException ignored) {}
            return out;
        }
    }

    private static final class HttpResult {
        final int code;
        final String body;
        final Map<String, String> headers;

        HttpResult(int code, String body, Map<String, String> headers) {
            this.code = code;
            this.body = body;
            this.headers = headers;
        }

        String header(String name) {
            String value = headers.get(name == null ? "" : name.toLowerCase(Locale.US));
            return value == null ? "" : value;
        }
    }

    /** Internal signal: restart the whole tus upload when a final response was lost. */
    private static final class RestartUpload extends Exception {}

    private BufferClient() {}

    // ── Discovery and GraphQL ───────────────────────────────────────────

    private static String channelIssue(JSONObject channel) {
        if (channel.optBoolean("isDisconnected", false)) {
            return "Reconnect this TikTok channel in Buffer.";
        }
        if (channel.optBoolean("isLocked", false)) {
            return "This TikTok channel is locked in Buffer.";
        }
        if (channel.optBoolean("isQueuePaused", false)) {
            return "Resume this channel's queue in Buffer first.";
        }
        JSONArray allowed = channel.optJSONArray("allowedActions");
        if (allowed != null) {
            boolean canSchedule = false;
            for (int i = 0; i < allowed.length(); i++) {
                if ("scheduleUpdates".equals(allowed.optString(i))) {
                    canSchedule = true;
                    break;
                }
            }
            if (!canSchedule) return "This Buffer account cannot schedule posts for that channel.";
        }
        return "";
    }

    /** List TikTok channels connected to Buffer, including any channel that needs reconnecting. */
    public static List<Channel> discover(String token) throws BufferException {
        List<Channel> result = new ArrayList<>();
        JSONObject data = graphql(token, ORGANIZATIONS, new JSONObject(), false);
        JSONObject account = data.optJSONObject("account");
        JSONArray organizations = account == null ? null : account.optJSONArray("organizations");
        if (organizations == null) {
            throw new BufferException("Buffer did not return any workspaces for this API key.");
        }
        for (int i = 0; i < organizations.length(); i++) {
            JSONObject org = organizations.optJSONObject(i);
            if (org == null) continue;
            String orgId = org.optString("id", "");
            String workspace = org.optString("name", "");
            if (orgId.isEmpty()) continue;
            JSONObject variables = new JSONObject();
            try {
                variables.put("org", orgId);
                JSONObject response = graphql(token, CHANNELS, variables, false);
                JSONArray channels = response.optJSONArray("channels");
                if (channels == null) continue;
                for (int c = 0; c < channels.length(); c++) {
                    JSONObject channel = channels.optJSONObject(c);
                    if (channel == null || !"tiktok".equalsIgnoreCase(channel.optString("service"))) {
                        continue;
                    }
                    String id = channel.optString("id", "");
                    if (id.isEmpty()) continue;
                    result.add(new Channel(id, channel.optString("name", ""),
                            channel.optString("displayName", ""), orgId, workspace,
                            channelIssue(channel)));
                }
            } catch (JSONException ignored) {}
        }
        if (result.isEmpty()) {
            throw new BufferException("No TikTok channel is connected to Buffer. Connect your TikTok in Buffer first, then try again.");
        }
        return result;
    }

    private static JSONObject graphql(String token, String query, JSONObject variables,
                                      boolean mutation) throws BufferException {
        JSONObject body = new JSONObject();
        try {
            body.put("query", query);
            if (variables != null && variables.length() > 0) body.put("variables", variables);
        } catch (JSONException ignored) {}
        Map<String, String> headers = new HashMap<>();
        headers.put("Content-Type", "application/json; charset=utf-8");
        headers.put("Accept", "application/json");
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        HttpResult reply = sendWithRetry("POST", API, token, headers, bytes, 200, mutation);
        JSONObject payload = parseObject(reply.body);
        if (payload == null) {
            if (mutation) throw new BufferUncertain("Buffer returned an unreadable response to a state-changing request.");
            throw new BufferException("Buffer returned an unreadable response.");
        }
        JSONArray errors = payload.optJSONArray("errors");
        if (errors != null && errors.length() > 0) {
            JSONObject first = errors.optJSONObject(0);
            String message = first == null ? "" : first.optString("message", "");
            String code = first == null ? "" : first.optJSONObject("extensions") == null ? ""
                    : first.optJSONObject("extensions").optString("code", "");
            if ("NOT_FOUND".equals(code)) {
                throw new BufferNotFound(redact(message.isEmpty() ? "Buffer could not find that item." : message, token));
            }
            if (mutation && uncertainMutationCode(code)) {
                throw new BufferUncertain(redact(message.isEmpty()
                        ? "Buffer could not confirm whether the change was applied." : message, token));
            }
            throw new BufferException(redact(message.isEmpty() ? "Buffer rejected the request." : message, token));
        }
        JSONObject data = payload.optJSONObject("data");
        if (data == null) {
            if (mutation) throw new BufferUncertain("Buffer did not confirm whether the change was applied.");
            throw new BufferException("Buffer did not return the requested data.");
        }
        return data;
    }

    private static boolean uncertainMutationCode(String code) {
        return "UNEXPECTED".equals(code) || "INTERNAL_SERVER_ERROR".equals(code)
                || "INTERNAL".equals(code) || "SERVICE_UNAVAILABLE".equals(code)
                || "BAD_GATEWAY".equals(code) || "GATEWAY_TIMEOUT".equals(code)
                || "TIMEOUT".equals(code);
    }

    // ── Uploads (tus) ───────────────────────────────────────────────────

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }

    private static String safeFilename(String proposed) {
        String name = proposed == null ? "" : proposed.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.replaceAll("[\\r\\n\\u0000]", "").trim();
        String lower = name.toLowerCase(Locale.US);
        if (!(lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".m4v")
                || lower.endsWith(".avi") || lower.endsWith(".webm"))) {
            name = "video.mp4";
        }
        if (name.length() > 180) {
            String extension = name.substring(name.lastIndexOf('.'));
            name = name.substring(0, Math.max(1, 180 - extension.length())) + extension;
        }
        return name.isEmpty() ? "video.mp4" : name;
    }

    private static JSONObject parseObject(String json) {
        try {
            return new JSONObject(json);
        } catch (Exception error) {
            return null;
        }
    }

    private static JSONObject parseAsset(String json, String token) throws BufferException {
        JSONObject asset = parseObject(json);
        if (asset == null || !"video".equals(asset.optString("type"))
                || !"ready".equals(asset.optString("status")) || asset.optString("id", "").isEmpty()) {
            throw new BufferException("Buffer did not confirm that the video is stored and ready.");
        }
        return asset;
    }

    private static byte[] readChunk(File file, long offset, int length) throws IOException {
        byte[] data = new byte[length];
        try (FileInputStream input = new FileInputStream(file)) {
            long skipped = 0;
            while (skipped < offset) {
                long step = input.skip(offset - skipped);
                if (step <= 0) {
                    if (input.read() < 0) throw new IOException("The video ended during upload.");
                    skipped++;
                } else {
                    skipped += step;
                }
            }
            int read = 0;
            while (read < length) {
                int step = input.read(data, read, length - read);
                if (step < 0) throw new IOException("The video changed during upload.");
                read += step;
            }
        }
        return data;
    }

    private static long headOffset(String location, String token) throws IOException {
        Map<String, String> headers = new HashMap<>();
        headers.put("Tus-Resumable", "1.0.0");
        HttpResult reply = sendOnce("HEAD", location, token, headers, null);
        if (reply.code != 200) return -1;
        try {
            return Long.parseLong(reply.header("upload-offset"));
        } catch (NumberFormatException error) {
            return -1;
        }
    }

    /**
     * Upload a local video and return the ready Buffer asset ID.
     * Small files are sent in one request (as Buffer recommends), larger files in 48 MB parts.
     */
    public static String uploadVideo(File file, String displayFilename, String token,
                                     String organizationId, Progress progress)
            throws BufferException {
        if (file == null || !file.isFile()) {
            throw new BufferException("The saved video is missing. Edit the post and choose it again.");
        }
        long length = file.length();
        if (length <= 0 || length > MAX_VIDEO) {
            throw new BufferException("Buffer requires a nonempty video no larger than 1 GB.");
        }
        String metadata = "filename " + base64(safeFilename(displayFilename))
                + ",organizationId " + base64(organizationId);
        Map<String, String> creation = new HashMap<>();
        creation.put("Tus-Resumable", "1.0.0");
        creation.put("Upload-Length", String.valueOf(length));
        creation.put("Upload-Metadata", metadata);
        if (progress != null) progress.onProgress(0);

        if (length <= CHUNK) {
            Map<String, String> headers = new HashMap<>(creation);
            headers.put("Content-Type", "application/offset+octet-stream");
            byte[] data;
            try {
                data = readChunk(file, 0, (int) length);
            } catch (IOException error) {
                throw new BufferException("CueFrame could not read the saved video. Try choosing it again.");
            }
            HttpResult reply = null;
            for (int attempt = 0; attempt < 3; attempt++) {
                try {
                    HttpResult result = sendOnce("POST", UPLOADS, token, headers, data);
                    if (result.code == 201) {
                        reply = result;
                        break;
                    }
                    if (result.code == 429 || result.code >= 500) {
                        if (attempt == 2) throw apiError(result, token);
                        sleep(backoffMs(result, attempt));
                        continue;
                    }
                    throw apiError(result, token);
                } catch (IOException error) {
                    if (attempt == 2) {
                        throw new BufferException("Could not reach Buffer while uploading the video. Check your connection and try again.");
                    }
                    sleep(1000L * (attempt + 1));
                }
            }
            if (reply == null) throw new BufferException("Buffer did not complete the video upload.");
            if (progress != null) progress.onProgress(100);
            return parseAsset(reply.body, token).optString("id");
        }

        // Large files: initialize once, then PATCH 48 MB parts. If a part's connection drops,
        // HEAD tells us how many bytes Buffer already has, so we continue from that offset.
        for (int run = 0; run < 2; run++) {
            try {
                Map<String, String> initHeaders = new HashMap<>(creation);
                HttpResult init = sendWithRetry("POST", UPLOADS, token, initHeaders, null, 201, false);
                String rawLocation = init.header("location");
                if (rawLocation.isEmpty()) {
                    throw new BufferException("Buffer did not return an upload address.");
                }
                URL base = new URL(UPLOADS + "/");
                URL uploadUrl = new URL(base, rawLocation);
                if (!"https".equalsIgnoreCase(uploadUrl.getProtocol())
                        || !"uploads.buffer.com".equalsIgnoreCase(uploadUrl.getHost())
                        || !uploadUrl.getPath().startsWith("/uploads/")) {
                    throw new BufferException("Buffer returned an invalid upload address.");
                }
                String location = uploadUrl.toString();
                long offset = 0;
                HttpResult last = null;
                while (offset < length) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw new BufferException("The Buffer upload was interrupted.");
                    }
                    int partLength = (int) Math.min(CHUNK, length - offset);
                    byte[] part;
                    try {
                        part = readChunk(file, offset, partLength);
                    } catch (IOException error) {
                        throw new BufferException("CueFrame could not read the saved video. Try choosing it again.");
                    }
                    boolean advanced = false;
                    for (int attempt = 0; attempt < 4 && !advanced; attempt++) {
                        Map<String, String> headers = new HashMap<>();
                        headers.put("Tus-Resumable", "1.0.0");
                        headers.put("Content-Type", "application/offset+octet-stream");
                        headers.put("Upload-Offset", String.valueOf(offset));
                        try {
                            HttpResult result = sendOnce("PATCH", location, token, headers, part);
                            boolean finalPart = offset + partLength >= length;
                            if ((finalPart && result.code == 200) || (!finalPart && result.code == 204)) {
                                offset += partLength;
                                if (finalPart) last = result;
                                if (progress != null) {
                                    progress.onProgress((int) Math.min(100, (offset * 100L) / length));
                                }
                                advanced = true;
                            } else if (result.code == 429 || result.code >= 500) {
                                if (attempt == 3) throw new RestartUpload();
                                sleep(backoffMs(result, attempt));
                            } else {
                                throw apiError(result, token);
                            }
                        } catch (IOException error) {
                            if (attempt == 3) throw new RestartUpload();
                            long remote = -1;
                            try {
                                remote = headOffset(location, token);
                            } catch (IOException ignored) {}
                            if (remote > offset && remote <= offset + partLength) {
                                if (remote >= length) {
                                    // The last bytes arrived but the asset response was lost.
                                    throw new RestartUpload();
                                }
                                offset = remote;
                                advanced = true;
                            } else {
                                sleep(1000L * (attempt + 1));
                            }
                        }
                    }
                    if (!advanced) throw new RestartUpload();
                }
                if (last == null) throw new RestartUpload();
                if (progress != null) progress.onProgress(100);
                return parseAsset(last.body, token).optString("id");
            } catch (RestartUpload restart) {
                if (run == 1) {
                    throw new BufferException("The video upload was interrupted repeatedly. Check your connection and try again.");
                }
            } catch (IOException error) {
                if (run == 1) {
                    throw new BufferException("Could not reach Buffer while uploading the video. Check your connection and try again.");
                }
            }
        }
        throw new BufferException("Buffer did not complete the video upload.");
    }

    // ── Publishing ─────────────────────────────────────────────────────

    /** Create the Buffer post after its video asset is ready. */
    public static JSONObject createPost(BufferConfig config, Post post, String assetId)
            throws BufferException {
        return createPost(config.token(), config.channelId(), post, assetId);
    }

    /**
     * Immutable-credential variant used while an upload is in flight, so disconnecting Buffer
     * midway cannot switch the account that receives the finished asset.
     */
    public static JSONObject createPost(String token, String channelId, Post post, String assetId)
            throws BufferException {
        JSONObject settings = new JSONObject();
        try {
            settings.put("isAiGenerated", false);
            settings.put("isBrandedContent", false);
            settings.put("isBrandOrganic", false);
        } catch (JSONException ignored) {}
        JSONObject metadata = new JSONObject();
        JSONObject input = new JSONObject();
        JSONObject video = new JSONObject();
        JSONArray assets = new JSONArray();
        JSONObject asset = new JSONObject();
        try {
            metadata.put("tiktok", settings);
            video.put("id", assetId);
            asset.put("video", video);
            assets.put(asset);
            input.put("channelId", channelId);
            input.put("assets", assets);
            input.put("text", post.caption == null ? "" : post.caption);
            input.put("mode", "customScheduled");
            input.put("schedulingType", "automatic");
            input.put("dueAt", Instant.ofEpochMilli(post.dueAt).toString());
            input.put("saveToDraft", false);
            input.put("needsApproval", false);
            input.put("metadata", metadata);
        } catch (JSONException error) {
            throw new BufferException("CueFrame could not prepare the Buffer schedule request.");
        }
        JSONObject variables = new JSONObject();
        try {
            variables.put("input", input);
        } catch (JSONException ignored) {}
        JSONObject data = graphql(token, CREATE, variables, true);
        JSONObject result = data.optJSONObject("createPost");
        if (result == null) {
            throw new BufferUncertain("Buffer did not confirm whether the post was scheduled.");
        }
        String message = result.optString("message", "");
        if (!message.isEmpty()) {
            String type = result.optString("__typename", "");
            String safe = redact(message, token);
            if ("UnexpectedError".equals(type) || "RestProxyError".equals(type)) {
                throw new BufferUncertain(safe);
            }
            throw new BufferException(safe);
        }
        JSONObject remote = result.optJSONObject("post");
        if (remote == null || remote.optString("id", "").isEmpty()) {
            throw new BufferUncertain("Buffer did not return a post ID. Check Buffer before trying again.");
        }
        return remote;
    }

    public static JSONObject status(BufferConfig config, String remoteId) throws BufferException {
        return status(config.token(), remoteId);
    }

    public static JSONObject status(String token, String remoteId) throws BufferException {
        JSONObject variables = new JSONObject();
        try {
            variables.put("id", remoteId);
        } catch (JSONException ignored) {}
        JSONObject data = graphql(token, STATUS, variables, false);
        JSONObject remote = data.optJSONObject("post");
        if (remote == null || !remoteId.equals(remote.optString("id", ""))) {
            throw new BufferException("Buffer no longer lists this post. It may have been removed there.");
        }
        return remote;
    }

    public static void cancel(BufferConfig config, String remoteId) throws BufferException {
        cancel(config.token(), remoteId);
    }

    public static void cancel(String token, String remoteId) throws BufferException {
        JSONObject variables = new JSONObject();
        try {
            variables.put("id", remoteId);
        } catch (JSONException ignored) {}
        JSONObject data = graphql(token, DELETE, variables, true);
        JSONObject result = data.optJSONObject("deletePost");
        if (result == null || !remoteId.equals(result.optString("id", ""))) {
            String message = result == null ? "" : result.optString("message", "");
            throw new BufferException(redact(message.isEmpty()
                    ? "Buffer did not confirm the cancellation." : message, token));
        }
    }

    public static String remoteError(JSONObject remote) {
        JSONObject error = remote == null ? null : remote.optJSONObject("error");
        return error == null ? "" : error.optString("message", "");
    }

    // ── HTTP plumbing ──────────────────────────────────────────────────

    private static HttpResult sendWithRetry(String method, String url, String token,
                                            Map<String, String> headers, byte[] body,
                                            int expected, boolean uncertain)
            throws BufferException {
        if (uncertain) {
            // Buffer's createPost/deletePost mutations have no idempotency key. Never resend
            // after bytes may have reached Buffer: an ambiguous outcome is surfaced as
            // BufferUncertain so the caller can mark the entry for review instead of
            // risking duplicate posts. Only a definitive 429/4xx rejection is safe to report.
            HttpResult reply;
            try {
                reply = sendOnce(method, url, token, headers, body);
            } catch (IOException error) {
                throw new BufferUncertain("Buffer did not confirm whether the change was applied. Check Buffer before trying again.");
            }
            if (reply.code == expected) return reply;
            if (reply.code == 429) throw apiError(reply, token);
            if (reply.code >= 500) {
                throw new BufferUncertain("Buffer returned a server error during a state-changing request. Check Buffer before trying again.");
            }
            throw apiError(reply, token);
        }
        BufferException lastError = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            HttpResult reply;
            try {
                reply = sendOnce(method, url, token, headers, body);
            } catch (IOException error) {
                if (attempt == 2) {
                    String message = "Could not reach Buffer. Check your internet connection and try again.";
                    throw new BufferException(message);
                }
                sleep(1000L * (attempt + 1));
                continue;
            }
            if (reply.code == expected) return reply;
            if (reply.code == 429 || reply.code >= 500) {
                lastError = apiError(reply, token);
                if (attempt == 2) {
                    throw lastError;
                }
                sleep(backoffMs(reply, attempt));
                continue;
            }
            throw apiError(reply, token);
        }
        throw lastError == null ? new BufferException("Buffer did not respond.") : lastError;
    }

    private static HttpResult sendOnce(String method, String url, String token,
                                       Map<String, String> headers, byte[] body)
            throws IOException {
        Request.Builder request = new Request.Builder()
                .url(url)
                .header("Authorization", "Bearer " + token)
                .header("User-Agent", "CueFrame/2.0 (Android)")
                .header("Accept", "application/json");
        if (headers != null) {
            for (Map.Entry<String, String> header : headers.entrySet()) {
                request.header(header.getKey(), header.getValue());
            }
        }
        RequestBody requestBody = null;
        if (body != null) {
            requestBody = RequestBody.create(body);
        } else if (!"GET".equals(method) && !"HEAD".equals(method)) {
            // OkHttp requires a body for POST/PATCH/PUT/DELETE method builders. An empty body
            // still produces a Content-Length: 0 request, which is how a tus upload is created.
            requestBody = RequestBody.create(new byte[0]);
        }
        request.method(method, requestBody);
        try (Response response = HTTP.newCall(request.build()).execute()) {
            Map<String, String> captured = new HashMap<>();
            for (String name : response.headers().names()) {
                String value = response.header(name);
                if (value != null) captured.put(name.toLowerCase(Locale.US), value);
            }
            String responseBody = response.body() == null ? "" : response.body().string();
            return new HttpResult(response.code(), responseBody, captured);
        }
    }

    private static long backoffMs(HttpResult reply, int attempt) {
        String retryAfter = reply.header("retry-after");
        try {
            long seconds = Long.parseLong(retryAfter.trim());
            if (seconds > 0) return Math.min(seconds, 30) * 1000L;
        } catch (NumberFormatException ignored) {}
        return (attempt + 1) * 1500L;
    }

    private static void sleep(long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
    }

    private static String redact(String message, String token) {
        String text = message == null ? "" : message;
        if (token != null && !token.isEmpty()) text = text.replace(token, "[hidden]");
        return text.length() > 600 ? text.substring(0, 600) : text;
    }

    private static BufferException apiError(HttpResult reply, String token) {
        JSONObject body = parseObject(reply.body);
        String detail = "";
        if (body != null) {
            detail = body.optString("error", "");
            if (detail.isEmpty()) detail = body.optString("message", "");
            if (detail.isEmpty()) {
                JSONArray errors = body.optJSONArray("errors");
                JSONObject first = errors == null ? null : errors.optJSONObject(0);
                if (first != null) detail = first.optString("message", "");
            }
        }
        if ("insufficient_scope".equals(detail)) {
            detail = "The Buffer API key is missing a required scope. Create a key with account:read, posts:read, posts:write and assets:write.";
        }
        if (detail.isEmpty()) {
            switch (reply.code) {
                case 400: detail = "Buffer rejected a value in the request."; break;
                case 401: detail = "Buffer rejected the API key. Check it or create a new one."; break;
                case 403: detail = "Buffer refused access. Check the key's account:read, posts:read, posts:write and assets:write scopes and its channel access."; break;
                case 409: detail = "Buffer's upload offset was out of date."; break;
                case 413: detail = "This video is larger than Buffer will accept."; break;
                case 415: detail = "Buffer does not support this video format. Try an H.264 MP4."; break;
                case 422: detail = "Buffer could not process this video. Try exporting it as an H.264 MP4."; break;
                case 429: detail = "Buffer is rate-limiting requests. Wait a moment and try again."; break;
                default: detail = "Buffer returned HTTP " + reply.code + "."; break;
            }
        }
        return new BufferException(redact(detail, token));
    }
}
