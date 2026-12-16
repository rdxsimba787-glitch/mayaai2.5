# API setup
MAYA never contains an API key. You paste your own key in **Menu → API Key**. It is stored with AES-256 encryption (Android Keystore) and sent only to the provider you select.

| Provider | Get a key | Default model |
|---|---|---|
| Google Gemini | https://aistudio.google.com/apikey (free tier available) | `gemini-2.0-flash` (supports images) |
| OpenRouter | https://openrouter.ai/keys | pick one with *Load free models* (names end in `:free`) |
| Custom | any OpenAI-compatible server (Groq, Together, local) | enter model + base URL such as `https://api.groq.com/openai/v1` |

Then **Menu → AI Model**: choose provider, model, press *Test connection*. Camera Vision and Screen Scan need a vision model.
Free models change over time; if one returns 404 pick another. A 429 error means the free quota is used up.
Weather uses Open-Meteo and needs no key. For a published product, keep keys on your own backend and call that from the app instead.
