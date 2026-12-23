"""Real PDFs are read with the real library, and one that would run something is still refused."""

import io

import pypdf
import pytest
from fpdf import FPDF
from pypdf.generic import ArrayObject, DictionaryObject, NameObject, TextStringObject

from specgraph_foundry.http_api.document_adapters import DocumentAdapterRegistry
from specgraph_foundry.http_api.document_security import DocumentSecurityLimits, InvalidDocumentError


def pdf(opening=None):
    page = FPDF()
    page.add_page()
    page.set_font("Helvetica", size=12)
    page.cell(0, 10, "The bell must ring.", new_x="LMARGIN", new_y="NEXT")
    page.cell(0, 10, "Then we sail.")
    writer = pypdf.PdfWriter(clone_from=io.BytesIO(bytes(page.output())))
    if opening is None:
        writer._root_object.pop("/OpenAction", None)
    else:
        writer._root_object[NameObject("/OpenAction")] = opening(writer)
    out = io.BytesIO()
    writer.write(out)
    return out.getvalue()


def text(raw):
    return DocumentAdapterRegistry(DocumentSecurityLimits(max_original_bytes=1_000_000)).derive_text(
        filename="a.pdf", declared_media_type="application/pdf", storage_media_type=None, raw=raw,
    ).derived_text


def action(kind, **more):
    entries = {NameObject("/S"): NameObject(kind), **{NameObject(f"/{k}"): v for k, v in more.items()}}
    return lambda writer: DictionaryObject(entries)


def test_nothing_hides_the_real_library():
    assert "site-packages" in pypdf.__file__ or "dist-packages" in pypdf.__file__


@pytest.mark.parametrize("opening", [
    None,
    lambda writer: ArrayObject([writer.pages[0].indirect_reference, NameObject("/Fit")]),
    action("/GoTo", D=TextStringObject("start")),
], ids=["no instruction", "a page to show", "a named place to show"])
def test_every_line_of_an_ordinary_pdf_is_read(opening):
    got = text(pdf(opening))
    assert "The bell must ring." in got and "Then we sail." in got


@pytest.mark.parametrize("opening", [
    action("/JavaScript", JS=TextStringObject("app.alert(1)")),
    action("/Launch", F=TextStringObject("a.exe")),
    action("/GoTo", D=TextStringObject("start"), Next=TextStringObject("more")),
], ids=["a script", "a program", "a place and then something more"])
def test_one_that_runs_something_when_opened_is_refused(opening):
    with pytest.raises(InvalidDocumentError, match="active content"):
        text(pdf(opening))
