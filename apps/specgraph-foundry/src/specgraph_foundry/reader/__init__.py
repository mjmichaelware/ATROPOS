"""Reading what a document asks for, by meaning rather than by its words.

The same intent can be put in endless words, so no list of words can find it.
Only a model can. This package is everything else: what to ask, whether an
answer can be trusted, what to do when two answers disagree, and what to say
when nobody answers. The model is a slot. Nothing in here knows which model
fills it, which language a document is in, or what the document is about.

A document is read three separate ways, the three answers are judged against
the original words, a second judge who has not seen the first does it again,
and whatever they still disagree on goes to the author as a question.
"""

from .pipeline import Atom, Reading, read_text
from .questions import Answers, Needs, Question
from .slot import NoAnswer, NoModel, ReadingIncomplete, Seats

__all__ = [
    "Answers", "Atom", "Needs", "NoAnswer", "NoModel", "Question", "Reading", "ReadingIncomplete",
    "Seats", "read_text",
]
