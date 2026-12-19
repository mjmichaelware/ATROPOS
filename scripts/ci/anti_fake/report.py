"""Collects findings and prints them as GitHub Actions annotations."""


class Report:
    def __init__(self) -> None:
        self.errors: list[str] = []
        self.warnings: list[str] = []

    def error(self, check: str, path: str, message: str) -> None:
        self.errors.append(f"::error file={path},title={check}::{message}")

    def warning(self, check: str, path: str, message: str) -> None:
        self.warnings.append(f"::warning file={path},title={check}::{message}")

    def emit(self) -> int:
        for line in self.warnings + self.errors:
            print(line)
        print(f"anti-fake gate: {len(self.errors)} error(s), {len(self.warnings)} warning(s)")
        return 1 if self.errors else 0
