# SpecGraph Foundry

> **No longer developed.** Work stopped in December 2026 together with [ATROPOS](../../README.md). Nothing gets fixed anymore, security problems included.

SpecGraph Foundry reads a document and lists what it asks for, with the exact words each point came from. It puts the work in an order that has no circles, and afterwards it holds the result against the document.

What has been tested is the machinery around the model: quotes are checked, no line is skipped, and it stops when it has no answer. How well a given model understands strangers' documents was never measured.

## How a document is read

A list of words cannot tell what somebody wants: the same wish can be put in endless ways, and "must" can be in a sentence that wants nothing. So a model does the reading, and code does everything a model cannot be trusted with.

1. **Three blind readings** of every passage: what it must do, as a story, and the furthest reading the exact words still allow.
2. **Two blind judges** hold what the readings found against the original words. Where they part, both look again and must copy the words that decide it. If they still disagree, it becomes a question for the author.
3. **Code** checks that every quoted word is really there, that every line was accounted for, and that every answer stays the one that was given. If something has no usable answer, the reading stops and says so. Nothing is guessed.

The prompts name no product, person or file, so the skill does not lean on any one document. Any model fits:

| Setting | Meaning |
| --- | --- |
| `SPECGRAPH_READER_URL`, `SPECGRAPH_READER_MODEL`, `SPECGRAPH_READER_KEY` | Any address that speaks the common chat format, local or hosted. The key may be left out. |
| `SPECGRAPH_READER_COMMAND` | A command-line model instead. The prompt goes to standard input, or where `{prompt}` stands. |
| `SPECGRAPH_WITNESS_...` | The same settings for the second judge. A different model is better; without one the first is asked again, blind, and the result says so. |
| `SPECGRAPH_READER_AT_ONCE` | How many questions may be open at once. Default 1. |
| `SPECGRAPH_READER_ANSWERS` | Where answers are kept. Default: `answers` beside the database. |

```bash
specgraph read plan.md                                  # what it asks for
specgraph complete plan.md rules.pdf --built ../project # is it all there?
```

`complete` reads what was made with the same two seats and marks each thing that was asked for as found, partly there, missing, made to go against it, or unclear, with the file, the lines and the words that show it. It ends with exit code 3 until everything is found. It works on any folder, this one included. Found means both readers can point at it; whether it runs takes running it.

A program that has models of its own can use `python -m specgraph_foundry.reader`, which hands out the questions and takes back the replies.

## From document to result

```mermaid
flowchart LR
    A[Document] --> B[Three blind readings]
    B --> C[Two blind judges]
    C --> D[What it asks for, with quotes]
    D --> E[Order of work]
    E --> F[Whoever builds it]
    F --> G[Held against the document]
    G -->|something is missing| F
```

## License

[Apache-2.0](LICENSE). See also [NOTICE](NOTICE).
