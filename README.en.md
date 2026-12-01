<div align="center">
  <img src="docs/images/icon.svg" width="128" alt="Pocket Travel icon: a pocket with a compass" />
  <h1>Pocket Travel</h1>
  <p><strong>A compass in your pocket for every trip.</strong></p>
  <p>Guide, map, Navigator, AI assistant and documents, even without internet. No server, no account, no data collected.</p>
  <p>
    <a href="README.md">Italiano</a> | <a href="README.en.md"><strong>English</strong></a>
  </p>
  <p>
    <a href="https://github.com/miracle091/pocket-travel/releases/latest"><img src="https://img.shields.io/github/v/tag/miracle091/pocket-travel?filter=v*&sort=semver&style=flat-square&logo=github&label=version" alt="Version" /></a>
    <a href="https://github.com/miracle091/pocket-travel/actions/workflows/android-ci.yml"><img src="https://img.shields.io/github/actions/workflow/status/miracle091/pocket-travel/android-ci.yml?branch=main&style=flat-square&logo=github-actions&label=build" alt="Build status" /></a>
    <a href="#installation"><img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?style=flat-square&logo=android&logoColor=white" alt="Android 8.0 or later" /></a>
    <a href="https://kotlinlang.org"><img src="https://img.shields.io/badge/kotlin-2.4-7F52FF?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin" /></a>
    <a href="https://developer.android.com/compose"><img src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-4285F4?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose" /></a>
    <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-blue?style=flat-square" alt="MIT license" /></a>
    <a href="CONTRIBUTING.en.md"><img src="https://img.shields.io/badge/contributions-welcome-brightgreen?style=flat-square" alt="Contributions welcome" /></a>
  </p>
  <p>
    <img src="docs/images/guide.png" width="200" alt="San Marino guide with the topic filters, the weather, emergency numbers and the embassy of the user's country" />
    <img src="docs/images/map.png" width="200" alt="Offline map of San Marino with points of interest and the filters button with the number of hidden categories" />
    <img src="docs/images/route.png" width="200" alt="Navigator with a walking route to a café in San Marino: time, distance and the start button" />
  </p>
  <p><sub>The screenshots show the app in Italian; the whole app is also available in English.</sub></p>
</div>

---

## Contents

- [Installation](#installation)
- [Features](#features)
- [Why Pocket Travel?](#why-pocket-travel)
- [AI assistant](#ai-assistant)
- [Screenshots](#screenshots)
- [Data and privacy](#data-and-privacy)
- [Help and contributions](#help-and-contributions)
- [For developers](#for-developers)
- [License](#license)

## Installation

Pocket Travel runs on **Android 8.0 or later** and is distributed only on GitHub.

1. 📥 Download `app-release.apk` from the [latest version](https://github.com/miracle091/pocket-travel/releases/latest) and install it.
2. ⚙️ On first launch, choose language, travel modes and nationality.
3. 🌍 Download the countries of the trip, preferably over Wi-Fi and before leaving: then everything works offline.

> **Note.** Without the road network the Navigator cannot calculate routes: it is added from the country's Content, like house numbers and public transport.

The app announces new versions with a notification; the changes are in the [CHANGELOG](CHANGELOG.md) (in Italian).

To install updates automatically you can use [Obtainium](https://github.com/ImranR98/Obtainium): add the app with the address `https://github.com/miracle091/pocket-travel` and turn on "Verify the 'latest' tag", because the same repository also publishes the country data.

## Features

| | Feature | What it does |
|---|---|---|
| 📖 | **Guide** | What to see, where to eat, how to get around and safety for each country and city; quick facts, emergency numbers, embassies, 7-day weather |
| 💉 | **Vaccinations** | Required, recommended and to discuss with a doctor, calculated offline from departure, stopovers and countries visited |
| 🗺️ | **Map** | Restaurants, hotels, pharmacies, ATMs and much more, with hours and contacts, filtered by travel mode |
| 🧭 | **Navigator** | Walking, cycling and driving routes, across countries too, with turn-by-turn navigation even with the screen off |
| 🚌 | **Public transport** | Departures in the next three hours at stops and stations, for open-data networks in 32 countries, mostly in Europe, and in the United States, Canada, Australia, New Zealand and Japan; stops within 500 meters with their next departures; with a connection, real-time delays, canceled trips and service alerts where the operator publishes them; tapping a departure shows all the stops of the trip |
| 🤖 | **AI assistant** | Short answers based on the downloaded guide and the notes, even without internet |
| 🔐 | **Documents and notes** | Encrypted passport and tickets, unlocked with fingerprint or face; encrypted travel notes |
| 🏛️ | **Official sources** | Foreign ministry of the user's country, WHO and CDC |

The 366 regions are updated every week and their content is downloaded separately; the light map and the car-only road network take about 40% less space. Interface, guides and assistant are in Italian and English.

## Why Pocket Travel?

| Situation | With an online app | With Pocket Travel |
|---|---|---|
| **Finding a pharmacy without a connection** | The map does not load | Offline map and points of interest |
| **Reaching an address without roaming** | No route | Offline Navigator, across countries too |
| **Catching a bus** | Local app, often online only | Departures in the stop's card, with delays when online |
| **Asking about the city** | Web search | AI assistant on the device, even on a plane |
| **Protecting personal data** | Account and data on a server | No account, everything stays on the device |

## AI assistant

The assistant answers in at most three sentences, only with what it finds in the guide and the notes, and says when the guide is not enough. The engine is chosen in **Settings → AI assistant**.

The question can also be dictated with the microphone in the field, from Android 12, with both engines. Voice recognition runs on the device, also without internet, with the phone's language pack: the app receives only the text, which stays in the field to be corrected before sending. "Listen" under each answer reads it aloud with a voice installed on the device, also without internet, and the text stays on the phone; only with "Online voices for Listen" turned on in the settings can text-to-speech use an online voice, which receives the text of the answer.

### 📱 On device (offline)

The model runs on the device and no data leaves it. Conversations are saved in the history, encrypted on the device: it opens with strong biometrics (fingerprint or face) and is deleted from the Settings. It needs at least 3 GB of RAM; the app suggests the right model for the RAM and the app language (from 8 to 12 GB the 2B, which is faster) and updates it when it improves. In the table, the model of the next row can be chosen too (with 3 GB the 4 GB one, with 4 GB the 6 GB one, with 6 GB the 8 GB one): the app warns that the model needs more RAM and that the app may slow down or close.

| RAM | Trained on the guides (Italian) | Trained on the guides (English) | Official |
|---|---|---|---|
| 4 GB | [Pocket Travel 0.8B](tools/data-pipeline/model-cards/qwen3.5-0.8b-travel-it-GGUF.md) – 0.55 GB | [Pocket Travel 0.8B](tools/data-pipeline/model-cards/qwen3.5-0.8b-travel-en-GGUF.md) – 0.55 GB | [Qwen3.5 0.8B](https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF) – 0.56 GB |
| 6 GB | [Pocket Travel 2B](tools/data-pipeline/model-cards/qwen3.5-2b-travel-it-GGUF.md) – 1.36 GB | [Pocket Travel 2B](tools/data-pipeline/model-cards/qwen3.5-2b-travel-en-GGUF.md) – 1.36 GB | [Qwen3.5 2B](https://huggingface.co/unsloth/Qwen3.5-2B-GGUF) – 1.34 GB |
| 8 GB or more | [Pocket Travel 4B](tools/data-pipeline/model-cards/qwen3.5-4b-travel-it-GGUF.md) – 3.06 GB | [Pocket Travel 4B](tools/data-pipeline/model-cards/qwen3.5-4b-travel-en-GGUF.md) – 3.06 GB | [Qwen3 4B Instruct 2507](https://huggingface.co/unsloth/Qwen3-4B-Instruct-2507-GGUF) – 2.55 GB |

The six models trained on the guides are also in the [Pocket Travel collection](https://huggingface.co/collections/pockettravel/pocket-travel) on Hugging Face.

### ☁️ Online (with a personal API key)

The assistant uses an AI service with the user's own API key, saved encrypted on the device and sent only to that service. The question goes to the service with the most relevant texts from the downloaded guides, and the answer cites the section used. The personal note, the location, the departure country and the nationality are sent only with **Send personal data to the service** on (off at first). With models that read images, a photo from the gallery or the camera can go with the question, to read signs, menus and tickets: it is sent only with **Send photos to the service** on for that service, or after **Send** in the notice at the first photo, and the app removes location, date and the other photo details first. Usage is billed to the user's account with the service. In the app, choose the service, paste the key and tap **Save key**; **Create the key on …** opens the right page.

The models offered for each service, with the estimated cost of 100 questions, come from a signed list that the app downloads when the assistant opens with the Online engine: the list changes without updating the app. With the saved key the app hides the models the account cannot use. Current models:

| Service | Automatic model | More accurate |
|---|---|---|
| [ChatGPT (OpenAI)](https://platform.openai.com/api-keys) | `gpt-6-luna` | `gpt-5.6-terra` |
| [Mistral AI](https://console.mistral.ai/api-keys) | `mistral-small-latest` | `mistral-large-latest` |
| [Gemini (Google)](https://aistudio.google.com/apikey) | `gemini-3.5-flash-lite` | `gemini-3.6-flash`, `gemini-4-argon` |
| [Claude (Anthropic)](https://platform.claude.com/settings/keys) | `claude-haiku-5-5` | `claude-sonnet-5-5` |
| [Regolo.ai](https://dashboard.regolo.ai/) | `mistral-small-4-119b` | `qwen3.8-27b` |
| [Scaleway](https://console.scaleway.com/iam/api-keys) | `mistral-small-3.2-24b-instruct-2506` | `mistral-medium-3.5-128b` |
| [Inceptron](https://console.inceptron.io/dashboard/account) | `zai-org/GLM-5.3-Flash` | `zai-org/GLM-5.3` |
| [Fireworks AI](https://app.fireworks.ai/settings/users/api-keys) | `accounts/fireworks/models/glm-5p3-flash` | `accounts/fireworks/models/glm-5p3` |
| [DeepInfra](https://deepinfra.com/dash/keys) | `mistralai/Mistral-Small-3.2-24B-Instruct-2506` | `zai-org/GLM-5.3` |
| [Groq](https://console.groq.com/keys) | `openai/gpt-oss-120b` | – |
| [OpenRouter](https://openrouter.ai/keys) | `openai/gpt-6-luna` | `anthropic/claude-sonnet-5.5` |
| [Z.ai (GLM)](https://z.ai/manage-apikey/apikey-list) | `glm-5.3-flash` | `glm-5.3` |
| [Alibaba Cloud (Qwen)](https://modelstudio.console.alibabacloud.com/eu-central-1?tab=dashboard#/api-key) | `qwen3.8-flash` | `qwen3.8-max` |
| [Cloudflare Workers AI](https://dash.cloudflare.com/?to=/:account/ai/workers-ai) | `@cf/google/gemma-4-26b-a4b-it` | `@cf/qwen/qwen3.8-27b` |
| [Infomaniak](https://manager.infomaniak.com/v3/ng/products/cloud/ai-tools) | `mistralai/Mistral-Small-4-119B-2603` | `Qwen/Qwen3.5-397B-A17B-FP8` |

In the app the services are grouped by what they do with the questions: **Questions not kept**, **Questions kept for abuse checks** (up to 55 days for Gemini, 30 for the others) and **Training on the free plan** (Mistral AI). **Privacy commitments** opens the chosen service's page. OpenRouter sends the question only to providers that don't keep it. Cloudflare, Infomaniak and Alibaba Cloud also ask for the account, product or workspace ID.

OpenRouter also offers `inclusionai/ling-3.2-flash:free` (**Lighter**), free of charge: it is the only suggested model that works with a key without credit, which OpenRouter stops at $0 of spending. When a model's daily quota runs out (the Gemini free plan allows 20 requests a day per model), **Automatic** sends the question to another model of the service and says so above the answer. With a chosen model, the quota message has buttons to ask the question again with another model or with the on-device model. `/model` in the question field lists the models and picks one (`/model automatic`, `/model device` or the name); typing `/` opens a menu above the field with the command, then the models. With **Other model** the app also suggests the service's other chat models that the account can use, with the estimated cost: the list is updated every week from the prices of [LiteLLM](https://github.com/BerriAI/litellm) and [models.dev](https://models.dev).

## Screenshots

<div align="center">
  <img src="docs/images/regions.png" width="200" alt="Downloaded countries and the others divided by continent, with search at the top and the button for the country map" />
  <img src="docs/images/guide.png" width="200" alt="San Marino guide with the topic filters, the weather, emergency numbers and the embassy of the user's country" />
  <img src="docs/images/map.png" width="200" alt="Offline map of San Marino with points of interest and the filters button with the number of hidden categories" />
  <img src="docs/images/route.png" width="200" alt="Navigator with a walking route to a café in San Marino: time, distance and the start button" />
</div>

<details>
<summary><strong>More screenshots</strong></summary>

<div align="center">
  <br/>
  <img src="docs/images/filters.png" width="260" alt="Map filters divided into groups, each with its own switches" />
  <img src="docs/images/navigator.png" width="260" alt="Navigator without a destination: the current location and nearby points of interest, with the “Search for a destination” search" />
  <br/>
  <sub>Map filters and the Navigator without a destination</sub>
  <br/><br/>
  <img src="docs/images/missing-routes.png" width="260" alt="Navigator from San Marino to Latvia: the countries whose road network is missing, in order along the way, with the size of each and the button to download them all" />
  <img src="docs/images/packages.png" width="260" alt="Downloadable content for San Marino" />
  <br/>
  <sub>A route across countries with missing road networks, and a country's content</sub>
  <br/><br/>
  <img src="docs/images/notes.png" width="260" alt="Documents with the Documents and Notes selector, on the travel notes" />
  <img src="docs/images/ai.png" width="260" alt="Online AI assistant: choice of service, with the services grouped by what they do with the questions (here the group “Questions not kept”) and the automatic model of each" />
  <br/>
  <sub>Travel notes and the service choice for the online AI assistant</sub>
</div>

</details>

## Data and privacy

The data comes from open projects: [Wikivoyage](https://en.wikivoyage.org) and [Wikipedia](https://en.wikipedia.org) for the guides, [OpenStreetMap](https://www.openstreetmap.org) and [Overture Maps](https://overturemaps.org) for maps and house numbers, [Wikidata](https://www.wikidata.org) for quick facts and embassies, Travel.gc.ca, TravelHealthPro and gov.uk for vaccinations and travel advice, [Frankfurter](https://frankfurter.dev) (a blend of central bank rates) for indicative exchange rates, [Open-Meteo](https://open-meteo.com) for the weather, [GDACS](https://www.gdacs.org), [USGS](https://earthquake.usgs.gov), [Meteoalarm](https://meteoalarm.org), the [National Weather Service](https://www.weather.gov) (NOAA), [Environment and Climate Change Canada](https://weather.gc.ca), [GeoNet](https://www.geonet.org.nz) and the [Japan Meteorological Agency](https://www.jma.go.jp/jma/indexe.html) for active alerts. Sources and licenses are on the [licenses page](https://miracle091.github.io/pocket-travel/licenses-en.html).

The app has no server of its own and collects no data about its users. The location stays on the device; the weather service receives only the approximate location, rounded to about 10 km. Active alerts are downloaded for the whole world, per country, per state (United States) or for the region's bounding box (Canada), never with the location, and the bounding box is applied on the device in every case. With "Alert notifications" on (More > Settings, off by default) the same check runs about every hour, also with the app closed. Real-time public transport delays and service alerts are downloaded from the network operator's site, which sees the IP address as with any web page, only while a stop's card is open and never in the background. Shortened map links are read online only after consent: Google, Apple or Mapy receives the link, the app name with the project address and the IP address. The data catalog is signed and the app rejects unsigned files.

## Help and contributions

<div align="center">

[![Wiki](https://img.shields.io/badge/📖_Wiki-Read-blue?style=for-the-badge)](https://github.com/miracle091/pocket-travel/wiki)
[![Issues](https://img.shields.io/badge/🐛_Issues-Open-red?style=for-the-badge)](https://github.com/miracle091/pocket-travel/issues)
[![Contributing](https://img.shields.io/badge/🤝_Contributing-Guidelines-green?style=for-the-badge)](CONTRIBUTING.en.md)
[![Code of conduct](https://img.shields.io/badge/📜_Code_of_conduct-Read-purple?style=for-the-badge)](CODE_OF_CONDUCT.en.md)

</div>

- 🐛 [Report a bug](https://github.com/miracle091/pocket-travel/issues/new) with the steps to reproduce it, the app version and the device.
- 🔒 Report vulnerabilities privately, with a [security advisory](https://github.com/miracle091/pocket-travel/security/advisories/new).
- 🗺️ Fix data errors at the source (Wikivoyage, OpenStreetMap, Wikidata): they reach the app with the weekly update.
- 🤝 To contribute code, translations or new public transport networks, follow the [guidelines](CONTRIBUTING.en.md) and the [code of conduct](CODE_OF_CONDUCT.en.md). Issues and pull requests can be written in Italian or English.

## For developers

<details>
<summary><strong>Requirements, commands and architecture</strong></summary>

Android Studio with **JDK 17** or later and Android 8.0 (API 26) are required; Gradle is included. The [developer guide](docs/GUIDA.md) explains how to build, test and generate the data; the [wiki](https://github.com/miracle091/pocket-travel/wiki) explains the technical choices. Both are in Italian.

llama.cpp and BRouter are git submodules in `third-party/`: clone the repository with `git -c core.longpaths=true clone --recurse-submodules https://github.com/miracle091/pocket-travel`, and download them in a clone without submodules with `git -c core.longpaths=true submodule update --init --depth 1`. `core.longpaths` is needed on Windows, where some llama.cpp paths exceed 260 characters.

| Command | What it does |
|---|---|
| `./gradlew :app:installDebug` | Installs the debug build |
| `./gradlew assembleDebug :app:assembleRelease lint detekt testDebugUnitTest :core:poi:test :core:tiles:test :core:transit-routing:test :tools:data-pipeline:content:test :app:dependencyGuard` | Runs the CI checks |
| `./gradlew :app:installDebug -PpocketTravel.manifestUrl=http://10.0.2.2:8000/manifest.json` | Uses a debug catalog, without signature checks |
| `./gradlew :app:assembleDebug -PpocketTravel.manifestUrl=http://10.0.2.2:8000/manifest.json -PpocketTravel.appStatusUrl=http://10.0.2.2:8000/app-status.json -PpocketTravel.versionCode=16` | Builds a debug APK that looks for app updates on the same server: `app-status.json` and, next to it, `app-release.apk`; `versionCode` sets the build's version number, to test updating from one build to another |
| `bun tools/dev/simulate-route.js 12` | Moves the emulator's GPS along the Navigator route, at 12 m/s; without bun, `node` runs it too |
| `bun tools/dev/simulate-route.js 12 --rumore=5 --deviazione=60:80` | The same, with 5 m of GPS error and, from second 60, an 80 m detour off the route |

```
┌────────────────────────────────────────────────────────────┐
│                       app (Compose)                        │
│          Countries · Navigator · Documents · More          │
└──────────────────────────────┬─────────────────────────────┘
                               │
┌──────────────────────────────┴─────────────────────────────┐
│                         feature/*                          │
│    guide · map (map, Navigator) · ai · vault · sources     │
│    ai with llama.cpp via JNI (submodule in third-party)    │
└──────────────────────────────┬─────────────────────────────┘
                               │
┌──────────────────────────────┴─────────────────────────────┐
│                           core/*                           │
│   data (Room) · sync (downloads, signatures) · ui · poi    │
│     routing-engine (BRouter, submodule in third-party)     │
└──────────────────────────────┬─────────────────────────────┘
                               │ signed catalog (ECDSA P-256)
┌──────────────────────────────┴─────────────────────────────┐
│                   GitHub Pages: catalog                    │
│     GitHub Releases: guides, maps, points of interest,     │
│       road networks, house numbers, public transport       │
│                  Hugging Face: AI models                   │
└──────────────────────────────┬─────────────────────────────┘
                               │ published by the pipeline (data nightly)
┌──────────────────────────────┴─────────────────────────────┐
│                    tools/data-pipeline                     │
│  OpenStreetMap · Overture · Wikivoyage · Wikidata · GTFS   │
└────────────────────────────────────────────────────────────┘
```

**Tech stack:** Kotlin 2.4, Jetpack Compose with Material 3, Hilt, Room with FTS search, MapLibre with PMTiles, BRouter, llama.cpp with GGUF models, WorkManager and OkHttp, detekt.

A fork can publish its own signed data and use it as a custom catalog (**More → Settings → Catalog**): the procedure is in [tools/data-pipeline/README.md](tools/data-pipeline/README.md).

</details>

## License

Code under the [MIT](LICENSE) license © 2026 miracle091. Third-party software, models and data have their own licenses, listed on the [licenses page](https://miracle091.github.io/pocket-travel/licenses-en.html).
