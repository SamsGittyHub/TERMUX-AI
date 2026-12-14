# Pocket Agent

Ultra-light Android coding agent. Your phone runs the agent loop; the model runs on your server.

- Zero third-party dependencies (Kotlin stdlib + Android framework only)
- 4 tools: `read`, `write`, `edit`, `bash` (Android `sh` + toybox)
- Any OpenAI-compatible endpoint: vLLM, llama.cpp server, Ollama, OpenRouter, Groq…
- API key encrypted with Android Keystore
- Model picker (pulls `/v1/models`), approval prompt for shell commands
- `!cmd` in the input box runs a shell command directly
- Reads `AGENTS.md` from the workspace for per-project rules
- Session persists across restarts

## Install
Download `pocket-agent.apk` from the **latest** release (built by GitHub Actions on every push).

## Server example (vLLM on the home box, reached over Tailscale)
```bash
vllm serve Qwen/Qwen3-Coder-30B-A3B-Instruct --enable-auto-tool-choice --tool-call-parser qwen3_coder --port 8000
```
Then in the app: Base URL `http://<tailscale-ip>:8000/v1`, Fetch models, Save.

The model **must support tool calling** on the server (vLLM: `--enable-auto-tool-choice` + the right `--tool-call-parser`).
