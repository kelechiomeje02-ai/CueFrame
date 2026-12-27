"""Optional, read-only Buffer API contract check.

Set BUFFER_CONTRACT_TOKEN to a personal Buffer API key to run it. It only asks for the
account's organization IDs/names; it never creates, edits, cancels or uploads anything.
"""

import json
import os
import unittest
import urllib.request


TOKEN = os.environ.get("BUFFER_CONTRACT_TOKEN", "").strip()
QUERY = "query Contract { account { organizations { id name } } }"


@unittest.skipUnless(TOKEN, "Set BUFFER_CONTRACT_TOKEN for the optional Buffer contract check")
class BufferContractTests(unittest.TestCase):
    def test_token_can_read_organizations(self):
        request = urllib.request.Request(
            "https://api.buffer.com",
            data=json.dumps({"query": QUERY}).encode("utf-8"),
            headers={
                "Authorization": f"Bearer {TOKEN}",
                "Content-Type": "application/json",
                "User-Agent": "CueFrame-contract-test/2.0",
            },
            method="POST",
        )
        with urllib.request.urlopen(request, timeout=30) as response:
            payload = json.loads(response.read().decode("utf-8"))
        self.assertNotIn("errors", payload)
        organizations = payload["data"]["account"]["organizations"]
        self.assertIsInstance(organizations, list)


if __name__ == "__main__":
    unittest.main()
