"""Adversarial tests for SD12-TT-04's purpose-tree check."""
import json
import unittest

import purpose_tree
import test_anti_fake


def tree(children, owns=None, scope=None):
    return {"scope": scope or ["src/main/kotlin/**/*.kt"], "root": {
        "id": "V", "level": "VISION", "title": "t", "statement": "If a, then b.", "owns": owns or [], "children": children,
        "duties": [{"duty": "carry " + c["id"], "by": c["id"]} for c in children]}}


def leaf(i, owns, statement="If x, then y."):
    return {"id": i, "level": "CAPABILITY", "title": "purpose", "statement": statement, "owns": owns, "children": []}


class PurposeTreeTest(test_anti_fake.GateTest):
    def run_tree(self, data):
        self.write(purpose_tree.TREE, json.dumps(data))
        self.write("src/main/kotlin/a/A.kt", "class A\n")
        self.write("src/main/kotlin/b/B.kt", "class B\n")
        self.commit()
        return self.run_check(purpose_tree)

    def test_fully_owned_tree_passes(self) -> None:
        report = self.run_tree(tree([leaf("C1", ["src/main/kotlin/a/**"]), leaf("C2", ["src/main/kotlin/b/B.kt"])]))
        self.assertEqual([], report.errors)

    def test_unowned_file_fails(self) -> None:
        report = self.run_tree(tree([leaf("C1", ["src/main/kotlin/a/**"])]))
        self.assertTrue(any("purpose-tree-unowned" in e and "B.kt" in e for e in report.errors))

    def test_contested_file_fails(self) -> None:
        report = self.run_tree(tree([leaf("C1", ["src/main/kotlin/**"]), leaf("C2", ["src/main/kotlin/b/**"])]))
        self.assertTrue(any("purpose-tree-contested" in e for e in report.errors))

    def test_more_than_five_children_fails(self) -> None:
        kids = [leaf(f"C{i}", []) for i in range(6)] + [leaf("CX", ["src/main/kotlin/**"])]
        self.assertTrue(any("more than 5 children" in e for e in self.run_tree(tree(kids)).errors))

    def test_charter_must_be_if_then(self) -> None:
        report = self.run_tree(tree([leaf("C1", ["src/main/kotlin/**"], statement="Handles stuff")]))
        self.assertTrue(any("if-then" in e for e in report.errors))

    def test_missing_tree_fails(self) -> None:
        self.write("src/main/kotlin/a/A.kt", "class A\n")
        self.commit()
        self.assertTrue(any("missing" in e for e in self.run_check(purpose_tree).errors))


if __name__ == "__main__":
    unittest.main()

    def test_parent_without_duties_or_with_foreign_duty_fails(self) -> None:
        t = tree([leaf("C1", ["src/main/kotlin/a/**"]), leaf("C2", ["src/main/kotlin/b/**"])])
        t["root"]["duties"] = [{"duty": "carry C1", "by": "C1"}, {"duty": "stray", "by": "ELSEWHERE"}]
        errors = " ".join(self.run_tree(t).errors)
        self.assertIn("C2 carries no duty", errors)
        self.assertIn("not a child", errors)
        del t["root"]["duties"]
        self.assertTrue(any("lists no duties" in e for e in self.run_tree(t).errors))

    def test_parent_without_drill_only_warns(self) -> None:
        report = self.run_tree(tree([leaf("C1", ["src/main/kotlin/a/**"])]))
        self.assertTrue(any("without an assembled drill: V" in w for w in report.warnings))
