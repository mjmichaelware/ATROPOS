# SPDX-License-Identifier: AGPL-3.0-only
"""What the address check must catch, and what it must leave alone."""
import unittest

import web_addresses as check


class WebAddresses(unittest.TestCase):
    SERVER = ['HttpRoute("GET", "/v1/queue", "x")', 'const val RUN = "/v1/run"', 'HttpRoute("POST", RUN, "x")',
              'if (path == "/v1/files") {}', 'path.startsWith("/v1/session/")']

    def missing(self, text):
        paths, prefixes = check.engine_addresses(self.SERVER)
        return [address for _, address in check.unanswered({"page.tsx": text}, paths, prefixes)]

    def test_an_address_nobody_answers_is_named(self):
        self.assertEqual(self.missing("read('/v1/queue'); read('/v1/agents');"), ["/v1/agents"])

    def test_every_way_the_engine_names_a_route_counts(self):
        self.assertEqual(self.missing("'/v1/run' `/v1/files` `/v1/session/${id}`"), [])

    def test_a_query_is_not_part_of_the_address(self):
        self.assertEqual(self.missing("`/v1/files?path=${p}` `/v1/queue${all ? '?limit=100' : ''}`"), [])

    def test_a_comment_calls_nothing(self):
        self.assertEqual(self.missing("/* '/v1/agents' */\n  // '/v1/agents'\n"), [])

    def test_a_value_inside_the_path_matches_the_contract(self):
        foundry = check.foundry_addresses('{"paths": {"/v1/plans/{plan_id}/verify": {}}}')
        self.assertEqual(list(check.called_addresses("`/v1/plans/${id}/verify`")), list(foundry))


if __name__ == "__main__":
    unittest.main()
