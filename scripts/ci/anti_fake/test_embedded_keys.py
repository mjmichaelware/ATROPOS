"""Adversarial tests for SD12-RP-06's embedded-key check."""
import base64
import json
import unittest

import embedded_keys
import test_anti_fake


def token(claims: dict) -> str:
    part = lambda value: base64.urlsafe_b64encode(json.dumps(value).encode()).decode().rstrip("=")
    return ".".join((part({"alg": "HS256", "typ": "JWT"}), part(claims), "c2lnbmF0dXJl"))


class EmbeddedKeysTest(test_anti_fake.GateTest):
    def errors(self, text: str) -> list[str]:
        self.write("apps/web/src/keys.ts", text)
        self.commit()
        return self.run_check(embedded_keys).errors

    def test_an_issued_key_is_refused_without_repeating_it(self) -> None:
        key = token({"role": "service_role", "exp": 2108265948})
        errors = self.errors(f"const key = '{key}';\n")
        self.assertEqual(1, len(errors))
        self.assertIn("service_role", errors[0])
        self.assertNotIn(key, errors[0])

    def test_a_placeholder_and_a_name_from_the_environment_pass(self) -> None:
        self.assertEqual([], self.errors(f"const a = '{token({})}';\nconst b = process.env.SUPABASE_ANON_KEY;\n"))


if __name__ == "__main__":
    unittest.main()
