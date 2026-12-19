"""IDs a charter may guard. SD12-RP-01 replaces this with the requirements registry; until then
the known set is the August obligation registry, SD12's own atoms, and the documented atom
families of the source documents."""
import json
import os
import re

REGISTRY = "src/main/resources/atropos/registry/requirements.json"
OBLIGATIONS = "docs/completion/ATROPOS_CODE_OBLIGATION_REGISTRY.json"
SD12 = re.compile(r"^SD12-(TT-(0[1-9]|1[0-2])|AF-0[1-9]|RP-0[1-8]|HV-0[1-7])$")
FAMILIES = re.compile(
    r"^(SD([1-9]|1[01])-[A-Z0-9]+(-[A-Z0-9]+)*|INV-\d{3}|ST-\d{3}|SG-\d{3}|HIA-\d{3}|PF-\d{3}|DG-\d{3}|OD-\d{3}"
    r"|RC-\d{3}|HOE-(\d{4}|[A-F]\d{2})|P20-[A-Z]+\d{2}|SB-[ABC]\d{2}|DC-(DOP|TEL|AUD)-\d{3}|B-[A-Z]+(-[A-Z0-9]+)*"
    r"|C[1-4]-[A-Z0-9-]+|NS-\d{2}|[A-Z]\d{3}(-[a-z]+)?|\d{1,2}\.\d{1,2})$")


def _registry_ids() -> set[str]:
    for path in (REGISTRY, OBLIGATIONS):
        if os.path.exists(path):
            with open(path, encoding="utf-8") as handle:
                data = json.load(handle)
            rows = data.get("requirements") or data.get("obligations") or []
            ids = set()
            for row in rows:
                for key in ("id", "obligationId", "requirementId"):
                    if row.get(key):
                        ids.add(row[key])
            return ids
    return set()


_CACHE: set[str] | None = None


def is_known(guard: str) -> bool:
    global _CACHE
    if _CACHE is None:
        _CACHE = _registry_ids()
    return guard in _CACHE or bool(SD12.match(guard)) or bool(FAMILIES.match(guard))
