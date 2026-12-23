"""What is asked about something that has been made. The same rule holds as in `prompts`: name nothing."""

from __future__ import annotations

from .prompts import RULES, again, fill

_MAP = """\
Below are parts of something that has been made: files, each with a number and a path. Say what each one really makes happen.

""" + RULES + """
For every file write one to three lines, fields separated by ¦ (broken bar):
F ¦ file number ¦ what it makes happen for whoever or whatever uses it, 35 words at most
F ¦ file number ¦ NOTHING ¦ why, six words at most
- Go by what the contents do, not by names, comments or promises. Something that only says it does a thing, always gives the same answer, or was left unfinished does not do it: say that in plain words.
- NOTHING is for files that make nothing happen in the finished thing, such as notes and leftovers.
Every file needs a line. Reply with those lines only.

THE FILES
@FILES@
@AGAIN@"""

_FIND = """\
Below is a list of things that must be true of something that was made, and then the files it was made of, each with what it makes happen. For each thing, name the files somebody would have to open to find out whether it is true.

""" + RULES + """
For every thing write exactly one line, fields separated by ¦ (broken bar):
C ¦ number ¦ 3, 17        the file numbers, most likely first, eight at most
C ¦ number ¦ NONE         none of these files has anything to do with it
- Judge by meaning: what was asked for and the file that does it may share no word. Name a file that seems to do the opposite, too.
- When in doubt, name it: a file too many costs a look, a file too few hides something.
Every number needs a line. Reply with those lines only.

WHAT MUST BE TRUE
@ATOMS@

THE FILES
@FILES@
@AGAIN@"""

_LOOK = """\
Something was asked for, and something was made. Find out whether what was asked for is really there.

""" + RULES + """
For everything that must be true write exactly one line, fields separated by ¦ (broken bar):
V ¦ number ¦ KEPT ¦ file number ¦ lines ¦ words                          it is there: the lines that do it, and 3 to 12 words or signs copied exactly from them
V ¦ number ¦ PART ¦ file number ¦ lines ¦ words ¦ what is missing          only some of it is there
V ¦ number ¦ BROKEN ¦ file number ¦ lines ¦ words ¦ what it does instead    it is made to go against this
V ¦ number ¦ NONE ¦ what you looked for, eight words at most             it is not in these files
- Only what does it counts. A name, a comment, a message, a note or a trial run that says it is done does not. A fixed answer, an empty body, or a failure that is caught and forgotten is not it.
- Check every condition, number, name and limit. One that is missing or different makes it PART or BROKEN.
- If it leans on something that is not shown here, judge what is shown, and say in the last field what was not.
Every number needs a line. Reply with those lines only.

WHAT MUST BE TRUE
@ATOMS@

THE FILES (each line is "number<TAB>contents")
@FILES@
@AGAIN@"""


def what_it_does(files: str, refused: str = "") -> str:
    return fill(_MAP, FILES=files, AGAIN=again(refused))


def where_to_look(atoms: str, files: str, refused: str = "") -> str:
    return fill(_FIND, ATOMS=atoms, FILES=files, AGAIN=again(refused))


def is_it_there(atoms: str, files: str, refused: str = "") -> str:
    return fill(_LOOK, ATOMS=atoms, FILES=files, AGAIN=again(refused))
