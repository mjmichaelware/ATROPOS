"""Made-up texts about nothing we make, and what somebody who understands them would say.

Kept in one place so that `test_prompts` can prove none of it is in a prompt.
"""

BAKERY = {
    "Nobody's sourdough goes in the bin unless they said so.":
        ("must", "a loaf belongs to somebody", "it is thrown away only after its owner agrees"),
    "Bram finds his loaf on the shelf in the morning, because nothing gets tossed behind his back.":
        ("must", "a loaf belongs to somebody", "it is thrown away only after its owner agrees"),
    "I don't want you just chucking my bread mate, ask me first yeah?":
        ("must", "a loaf belongs to somebody", "it is thrown away only after its owner agrees"),
    "Old loaves are thrown out each night, no matter whose they are.":
        ("must", "at the end of each night", "old loaves are gone, whoever owns them"),
    "The oven has to be cold before anyone cleans it.":
        ("must", "someone cleans the oven", "it is already cold"),
}
NOISE = [
    "We must have eaten a hundred croissants that day.",
    "You must be joking, said the miller, and everybody laughed.",
]
FERRY = {
    "De veerpont vaart niet uit als er nog iemand op de loopplank staat.":
        ("must", "er staat nog iemand op de loopplank", "de pont blijft liggen"),
    "霧が出たら、船は港を離れない。": ("must", "霧が出ている", "船は港にとどまる"),
    "لا يصعد أحد إلى العبّارة بعد رنين الجرس الثاني.": ("must", "بعد رنين الجرس الثاني", "لا يصعد أحد إلى العبّارة"),
}
CHOIR = {
    "Whoever stands in the front row can see the conductor.":
        ("must", "always", "nothing blocks the view from the front row to the conductor"),
    "Late singers wait at the door until the piece is over.":
        ("must", "a singer arrives during a piece", "the singer stays at the door until it ends"),
    "The door may stay open in summer.": ("may", "in summer", "the door is open"),
}


def page(*lines: str) -> str:
    return "\n".join(lines) + "\n"
