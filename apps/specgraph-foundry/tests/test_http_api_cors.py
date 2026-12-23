import unittest

from specgraph_foundry.http_api.server import is_origin_allowed


class OriginAllowlistTest(unittest.TestCase):
    def test_exact_configured_origin_is_allowed(self):
        self.assertTrue(
            is_origin_allowed(
                "https://specgraph-foundry.vercel.app",
                {"https://specgraph-foundry.vercel.app"},
            )
        )

    def test_each_deployment_of_a_named_project_is_allowed(self):
        named = {"https://my-app-*-My-Team.vercel.app"}
        self.assertTrue(is_origin_allowed("https://my-app-pw5053xe9-my-team.vercel.app", named))
        for other in (
            "https://my-app--my-team.vercel.app",
            "https://my-app-a.b-my-team.vercel.app",
            "https://my-app-a-my-team.vercel.app.example.com",
            "http://my-app-a-my-team.vercel.app",
            "https://my-app-*-my-team.vercel.app",
            "https://my-app-a-my-teamxvercel.app",
        ):
            self.assertFalse(is_origin_allowed(other, named), other)

    def test_nobody_is_allowed_until_somebody_is_named(self):
        for origin in ("https://specgraph-foundry-a1-owner-projects.vercel.app", "https://example.com", ""):
            self.assertFalse(is_origin_allowed(origin, set()), origin)

    def test_a_star_alone_does_not_open_the_server(self):
        self.assertFalse(is_origin_allowed("https://evil.example.com", {"*"}))

    def test_different_vercel_project_is_rejected(self):
        self.assertFalse(
            is_origin_allowed(
                "https://some-other-app-abc123-someone-elses-projects.vercel.app",
                set(),
            )
        )

    def test_unrelated_origin_is_rejected(self):
        self.assertFalse(
            is_origin_allowed(
                "https://evil.example.com",
                {"https://specgraph-foundry.vercel.app"},
            )
        )


if __name__ == "__main__":
    unittest.main()
