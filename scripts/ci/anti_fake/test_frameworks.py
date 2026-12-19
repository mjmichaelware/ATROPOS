"""SD12-TT-01: the build ships kotlin.test with JUnit 4 only. A JUnit 5 (Jupiter) import in a
test compiles nowhere and breaks the whole suite, so it is refused at the gate."""
import re

from diff_range import added_lines

FOREIGN = re.compile(r"^\s*import\s+org\.junit\.jupiter\.")
TEST_ROOTS = ("src/test/", "core/src/commonTest/", "core/src/jvmTest/")


def check(report, base: str, head: str, files: list[tuple[str, str]]) -> None:
    for status, path in files:
        if status == "D" or not path.endswith(".kt") or not path.startswith(TEST_ROOTS):
            continue
        hits = [l.strip() for l in added_lines(base, head, path) if FOREIGN.search(l)]
        if hits:
            report.error("foreign-test-framework", path,
                         f"`{hits[0]}`: use kotlin.test (org.junit.jupiter is not on the test classpath)")
