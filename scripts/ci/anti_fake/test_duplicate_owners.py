import duplicate_owners
import test_anti_fake


class DuplicateOwnersTest(test_anti_fake.GateTest):
    def test_new_duplicate_fails_and_old_duplicate_warns(self) -> None:
        self.write("src/main/kotlin/a/Store.kt", "package a\n\nclass Store\n")
        self.write("src/main/kotlin/b/Old.kt", "package b\n\nobject Old\n")
        self.write("src/main/kotlin/c/Old.kt", "package c\n\nobject Old\n")
        self.base = self.commit()
        self.write("src/main/kotlin/b/Store.kt", "package b\n\ndata class Store(val x: Int)\n")
        self.commit()
        report = self.run_check(duplicate_owners)
        self.assertEqual(1, len(report.errors))
        self.assertIn("Store is declared in 2 packages", report.errors[0])
        self.assertEqual(1, len(report.warnings))

    def test_code_kept_in_a_string_declares_nothing(self) -> None:
        self.write("src/main/kotlin/a/Tree.kt", "package a\n\nclass Tree\n")
        self.write("src/main/kotlin/b/Writer.kt", 'package b\n\nval python = """\nclass Tree(Protocol):\n    pass\n"""\n')
        self.commit()
        report = self.run_check(duplicate_owners)
        self.assertEqual([], report.errors)
        self.assertEqual([], report.warnings)

    def test_single_owner_passes(self) -> None:
        self.write("src/main/kotlin/a/Only.kt", "package a\n\nclass Only\n")
        self.commit()
        report = self.run_check(duplicate_owners)
        self.assertEqual([], report.errors)
        self.assertEqual([], report.warnings)
