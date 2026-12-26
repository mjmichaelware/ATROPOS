<p align="center">
  <img src="docs/assets/atropos-wordmark.svg" alt="ATROPOS" width="480"/>
</p>

<p align="center"><strong>June 2026 – December 2026</strong></p>

<p align="center">
  <a href="README.md">English</a> ·
  <a href="README.es.md">Español</a> ·
  <a href="README.zh-CN.md">简体中文</a> ·
  <a href="README.fr.md">Français</a>
</p>

---

*In the old stories, three sisters hold the thread of every life. Clotho spins it, Lachesis measures it, and Atropos cuts it.*

I stopped working on ATROPOS in December 2026. I'm leaving all of it here, open, for anyone who can use a piece of it.

## What it was meant to be

I wanted to make big things without spending my life on the paperwork of making them. So I set out to build a system that could take a long document about something a person wanted, and keep working for weeks until every part of it was really there.

I built it mostly from a phone, with several AI agents as extra hands and a lot of arguing between them. In six months it grew to more than 4,000 source files.

## Why I stopped

While I was building it, the rest of the world was building it too. Work that no AI tool could do for me in June looks like a few sessions' work now. Meanwhile ATROPOS had started taking more of my time than it gave back, and a tool that does that should be put down, even by the person who made it.

ATROPOS never reached the goal itself. In our own tests it did not once build a complete program alone with a real AI model. I'd rather you hear that from me than find it out.

But the thing I was wishing for is arriving, and I got to spend six months learning how it works from the inside. I don't count that as a loss.

## What I found

**The meaning isn't in the words.** Here is one wish, said three ways:

> The system must never delete a file without asking the owner.
>
> Nobody's files disappear unless they said so.
>
> Ana knows her files will still be there in the morning, because nothing gets thrown out behind her back.

You heard the same wish three times. Our program, which went by lists of words, heard it once. You do something remarkable every time you understand another person, and most days you don't even notice.

**One reading is not enough.** We had long documents read three separate times, each in a different way. Of the 4,266 ideas that came out, 15% were noticed by only one of the three readings. We never finished checking which of those were right, but I stopped trusting a single reading of anything, my own included.

**Nobody should grade their own work.** The trouble we ran into most was software saying "done" when it wasn't. We found dozens of places like that, some of them in the very checks that were supposed to catch it. What helped was old and simple: someone else looks, and they compare it with what was asked for in the first place.

**Somebody has to want something.** A model can hold more knowledge than any of us, and it still waits for a person to care about something enough to ask. I built a very large machine around that moment and never found a replacement for it.

## If AI scares you

I understand why. I spent six months up close, watching it get things wrong almost every day. So this isn't a sales pitch.

The failures I saw were ones you'd recognize. It forgot things. It misunderstood. It said it was finished when it wasn't. People have been dealing with exactly that, in each other, for as long as there have been people, and we already know what helps: a second pair of eyes, clear limits, honest records, and someone who is allowed to say no.

There are real dangers too, and I won't tell you there aren't. They need people who care about them, and being worried is a good reason to be one of those people. You don't need permission or a degree to look closely, ask hard questions and expect good answers.

And here is what I'd want you to see. One person with a phone got to try something that used to take a company. Think about who else gets to try now: someone with a sick parent and a question, a kid in a town with no teacher for the thing they love, someone who has carried an idea for twenty years and never had the money.

Let it carry the paperwork. Keep the parts that make you who you are: learning the language, writing the page, being wrong, trying again. A good tool leaves you able to do more on your own than you could before you picked it up.

Nothing here was wasted. The thread is cut. Take whatever piece of it you can use, and go make the thing you've been wanting to make.

*Michael Ware*

---

## What came after

ATROPOS is the name of this project, and this project is over. What I'm making now is called The Threshold. It's a private page for one person's days, and none of its code is here.

## What's in here

| Where | What |
| --- | --- |
| [`src/`](src) | The engine and its terminal app, in Kotlin |
| [`apps/specgraph-foundry/`](apps/specgraph-foundry) | The reader: turns a document into a list of what it asks for, then checks what was built against it. If you only look at one thing, look here. |
| [`apps/meridian/`](apps/meridian) | Meridian, a personal workspace you can run on a phone |
| [`apps/web/`](apps/web) | The web app |
| [`app/`](app) | The Android app |
| [`docs/PROGRESS_LEDGER.md`](docs/PROGRESS_LEDGER.md) | The diary: what changed, why, and what was known to be broken |

### Meridian

Meridian is its own project. It is not ATROPOS under a new name, and it is not The Threshold.

[Meridian](apps/meridian) takes up one question from ATROPOS. When you return to unfinished work, can you recover what mattered, what actually happened and the next step you would choose now? The same question applies to learning a language, practicing a piece of music or revisiting a decision. A parallel is useful when you can also say where it ends.

The workspace runs independently of the retired engine. From this branch, run `cd apps/meridian && python .` in Termux. The [phone guide](apps/meridian/README.md) covers the source layout, private export and import, storage limits, optional local models and a path to self-hosting. The public copy starts with examples. Personal records and account access stay with their owner.

Many documents in this repository call something complete. They were written along the way, often by the agents doing the work. Where they disagree with the code, believe the code.

## If you want to run it

It installs and starts, but nobody is fixing it anymore, and that includes security problems. Programs it writes can read the files in your home folder. Try it on a machine or account that holds nothing you'd miss.

It needs Java 17 or newer.

```sh
curl -fsSL https://raw.githubusercontent.com/mjmichaelware/ATROPOS/main/install.sh | sh
```

```sh
npm install -g @mjmichaelware/atropos
```

It uses AI providers you already have keys for, or a local model through Ollama. The names it looks for are below, and [provider onboarding](docs/PROVIDER_ENVIRONMENT.md) has the details.

<details>
<summary>Provider settings</summary>

<!-- BEGIN GENERATED PROVIDER ENVIRONMENT TABLE -->
| Provider | Required environment names |
| --- | --- |
| Ollama | `OLLAMA_HOST`, `OLLAMA_MODEL` |
| Groq | `GROQ_API_KEY` |
| Cerebras | `CEREBRAS_API_KEY` |
| SambaNova | `SAMBANOVA_API_KEY` |
| Google Gemini | `GEMINI_API_KEY` |
| GitHub Models | `GITHUB_MODELS_TOKEN` |
| OpenRouter | `OPENROUTER_API_KEY` |
| Together AI | `TOGETHER_API_KEY` |
| Fireworks AI | `FIREWORKS_API_KEY` |
| Azure OpenAI | `AZURE_OPENAI_API_KEY`, `AZURE_OPENAI_ENDPOINT` |
| Cloudflare AI | `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID` |
| Cloudflare Workers | `CLOUDFLARE_API_TOKEN`, `CLOUDFLARE_ACCOUNT_ID` |
| Google Drive | `GOOGLE_APPLICATION_CREDENTIALS` |
| Jina Reader | `JINA_API_KEY` |
| DeepInfra | `DEEPINFRA_API_KEY` |
| Hugging Face | `HUGGINGFACE_API_KEY` |
| NVIDIA NIM | `NVIDIA_API_KEY` |
| SiliconFlow | `SILICONFLOW_API_KEY` |
| Supabase | `SUPABASE_URL`, `SUPABASE_ANON_KEY` |
| Pinecone | `PINECONE_API_KEY` |
| GitHub Actions | `GITHUB_TOKEN` |
| Google Cloud Free Tier | `GOOGLE_APPLICATION_CREDENTIALS` |
| DeepSeek | `DEEPSEEK_API_KEY` |
| DeepSeek Direct | `DEEPSEEK_API_KEY` |
| Cohere | `COHERE_API_KEY` |
| Mistral | `MISTRAL_API_KEY` |
| Anthropic | `ANTHROPIC_API_KEY` |
| OpenAI | `OPENAI_API_KEY` |
| xAI | `XAI_API_KEY` |
| AWS Bedrock | `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_REGION` |
| Fal.ai | `FAL_AI_API_KEY` |
| Replicate | `REPLICATE_API_TOKEN` |
| SerpAPI | `SERPAPI_API_KEY` |
<!-- END GENERATED PROVIDER ENVIRONMENT TABLE -->

</details>

## License

You can use it, change it and share it. The engine and the apps are under [AGPL-3.0](LICENSE): if you pass on a changed version, or let people use one over a network, they get your source code too. SpecGraph Foundry is under [Apache-2.0](apps/specgraph-foundry/LICENSE), which asks for much less. There is no warranty.

More in [LEGAL.md](LEGAL.md) and the [open-core boundary](docs/OPEN_CORE_BOUNDARY.md).

Copyright 2026 Michael Alonzo Ware and contributors.
