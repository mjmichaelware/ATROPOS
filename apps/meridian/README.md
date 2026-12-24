# Meridian

```sh
command -v python >/dev/null || pkg install -y python
python "$HOME/storage/downloads/Meridian-Termux.zip"
```

Run those commands after saving the ZIP to Android Downloads. With this source directory already open, run `python .` instead. Keep Termux running while you use the local page. If Android leaves the browser closed, open the address printed in Termux. A fresh private address appears after each restart. Ctrl+C stops the server.

Meridian began with a question left open by ATROPOS. When a person stops work, what has to survive for them to take it up again? A branch and a commit tell us where the code was. A person also needs a reason to return, evidence of what happened and the freedom to change their mind.

This edition runs independently from the retired engine. It needs Python 3 with SQLite and a modern browser. No package installation inside Python, account, provider or model is required. The first launch contains examples. The private hosted edition has a different database and a separate schedule.

## A first return

1. In **Here & now**, capture a sentence. Leave it at the margin if its place is unclear.
2. In **Intentions**, set a long horizon and one action close enough to take. A session can end with a handoff.
3. In **Witness**, distinguish the event from your reading of it. Name evidence that might change that reading. Leave any field open.
4. In **Parallels**, move an intention to the center. Compare the horizontal view of action with the vertical view of purpose. Accept, revise or dismiss a proposed connection. Record its limit.
5. When you return, use the handoff. Stop recording once you know what to do next.

A student and a programmer can both predict an outcome before looking up the answer. A passing test settles a particular example. The student may still be unable to explain the principle. That difference belongs alongside the parallel.

## A vocabulary for the source

A meridian connects a place on the ground to a way of orienting oneself. The name belongs to the instrument. The person holding it chooses the destination.

- [Attention](src/attention) contains the [present](src/attention/present.js), the [horizon](src/attention/horizon.js), [parallels](src/attention/parallels.js), [practice](src/attention/practice.js), [craft](src/attention/craft.js) and [response](src/attention/response.js). What matters in this situation, and what can I do?
- [Memory](src/memory) contains [beginnings](src/memory/beginnings.json), [witness](src/memory/witness.js), [sources](src/memory/sources.js) and [continuity](src/memory/continuity.js). How did I arrive here, and what can I verify?
- [Form](src/form) gives those distinctions visible shape. Entry, signs, seal, appearance, horizon, questions and order assemble the interface.
- [Threshold](src/threshold) separates what can pass between systems from what stays inside. Channels carry observations. Choices record consent and edits. The keeper checks requests in the hosted edition.
- [Continuity](tests/continuity.py) tests what survives a crash. [Discernment](tests/discernment.mjs) checks that a proposed parallel stays distinguishable from an accepted one and private history stays outside general search.

The center and margin draw on Jonathan Pageau’s work on symbolic patterns. The question of what deserves attention draws on John Vervaeke’s account of relevance realization. These names are an interpretation. Neither author reviewed the software.

Stable machine names preserve compatibility. Python starts at `__main__.py`. The build scripts, SQL schema, JSON keys, API paths and third-party license names keep their technical meanings. Historical records retain their own wording.

## What the measurements mean

**Craft** lets each repository keep its own branch, working directory, release, CI evidence, SWE-bench smoke results, phase, endpoints, tests, providers and environment notes. Save dated snapshots and compare total lines, languages, areas, changed files and revisions. One line per breakdown entry, such as `Kotlin 200`. Avoid summing overlapping repositories. A change in line count measures activity. It cannot certify a feature.

Use **Work** for steps, blockers, decisions and handoffs. **Handoff** writes a concise summary and a Termux checklist for one file. Review commands before pasting. Set a single test in repository settings. Use Nano with Ctrl+O, Enter and Ctrl+X. Prefer free routes. Store provider names and configuration hints only. Keep credentials outside the workspace.

**Stewardship** groups income, expenses and transfers. **Embodiment** keeps check-ins separate from past care. **Attention** distinguishes timed minutes from a count of viewing events. Daily totals override matching app timers. **Memory** indexes source descriptions and digests. The original files live separately. Timeline replay shows dated activity with present-day explicit connections. It cannot reconstruct every past interpretation.

## Carrying a private copy

Choose **Settings → Export JSON** in the hosted workspace. Include personal history only if you want it on this device. Use only an export you trust. It is plaintext and can contain sensitive data, filenames, notes and shell commands. Use the actual download name in the command below.

```sh
python "$HOME/storage/downloads/Meridian-Termux.zip" --profile carried --import "$HOME/storage/downloads/Meridian-YYYY-MM-DD.json"
```

The import initializes an unused profile. It refuses to overwrite an existing profile. On subsequent launches use `--profile carried` alone. The file index travels with the copy. Account permissions, original attachments and scheduled refreshes stay where they were. Changes on the phone and the site proceed independently. Protect each backup and remove any unwanted plaintext copies from shared storage.

The default database is `~/.local/share/meridian/personal.sqlite3`. Profiles have separate files under that directory. The server listens on phone loopback only. The temporary URL grants access while the process runs. Keep it private. The database uses local file permissions without a separate encryption layer. Uninstalling Termux or clearing its storage can erase it.

To request a new JSON file from the phone, run the following for the desired profile. Add `--include-history` only for a sensitive export. The command writes into `~/storage/downloads` and runs `termux-media-scan` when available.

```sh
python "$HOME/storage/downloads/Meridian-Termux.zip" --profile carried --export
```

## Dialogue, if wanted

The ordinary launch does no model inference. If a trusted local [llama.cpp server](https://github.com/ggml-org/llama.cpp/tree/master/tools/server) already serves an appropriate licensed instruct model at `127.0.0.1:8080`, add `--llama` to the launch command. Open **Channels → Ask a question**. A single request goes to `/v1/chat/completions` with the entered text. A compatible Llama or Qwen2.5 GGUF is one option. Model weights and a running server are separate. The device needs memory for both the model and its context.

The server can keep its own logs. Meridian supplies no automatic journal, retrieved documents, shell execution, account access or tool permissions to the model. The reply is transient. You decide what to copy into a note. Multi-turn history, retrieval, provider adapters and permissioned actions would each need separate work.

## Hosting and scale

The phone and hosted editions use the same basic contract. Each of `/api/state` and `/api/history` accepts a separate JSON document of up to 1,450,000 UTF-8 bytes. A write includes a revision. A stale revision returns HTTP 409. Settings measures each logical document independently of database allocation. The activity list retains its latest 500 events. Notes and snapshots have separate collections. Back up before approaching the limits.

The optional Worker source builds with `bash scripts/build.sh`, followed by `node scripts/validate-artifact.mjs`. It expects a D1 binding named `DB` using [the schema](drizzle/schema.sql). The public template refuses access by default. Only enable `TRUST_SITES_IDENTITY` behind a gateway that authenticates the owner, removes untrusted identity headers and supplies the verified identity. Keep the brief writer disabled unless a trusted service uses a separate secret in `FEED_TOKEN`. Set `PUBLIC_GITHUB_REPO` only to a public owner and repository. No account tokens, remote jobs or private records ship here.

For a larger installation, put binary files in private object storage and keep paths, hashes and permissions in a database. Store individual notes, links, observations and versions as separate rows. Keep the same checks on who can read a row and which revision an edit replaces. A terabyte requires its own storage plan and backup budget.

- [Supabase](https://supabase.com/docs) can provide authentication, Postgres with row-level security, and private Storage buckets.
- [BigQuery](https://cloud.google.com/bigquery/docs/introduction) can analyze a selected history of events. Send only fields needed for a specific question.
- [Vercel](https://vercel.com/docs/functions) can serve the interface and API after replacing the Worker identity headers, D1 binding and scheduler. A Git import alone will not provide those services.

None of these services is provisioned by this package.

## Building your own phone copy

From the repository root, run the following in Termux. The script gathers a fixed list of source files and the license. It refuses to replace an existing ZIP. Review any changes to the starter records before sharing a modified package.

```sh
cd apps/meridian && python scripts/gather.py
```

## Verification and license

```sh
python tests/continuity.py
node tests/discernment.mjs
bash scripts/build.sh
node scripts/validate-artifact.mjs
```

The persistence tests create temporary on-disk profiles and kill and restart the process. Pass a ZIP path to the Python test to exercise the packed edition. Tests use synthetic records. No ATROPOS build or paid service is involved.

Distributed under the repository’s [AGPL-3.0 license](../../LICENSE). The standalone archive includes the license at its root. [Lucide notices](src/form/signs-LICENSE.txt) accompany the icons.
