# AbsentMotion MCP relay (Cloudflare Worker, free)

Lets an AI app outside your Wi-Fi (Claude, Cursor, OpenCode, Codex, ...) talk to the
AbsentMotion app on your phone. The phone polls this worker outbound, so nothing is
listening on the phone and no port forwarding is needed.

## Deploy (free plan is enough)

```sh
cd cloudflare-relay
npx wrangler login
npx wrangler secret put MCP_TOKEN   # use the token shown in AbsentMotion settings
npx wrangler deploy
```

Wrangler prints your worker URL, e.g. `https://absentmotion-relay.<account>.workers.dev`.

## Use in AbsentMotion

1. Settings > Playback > turn on **Let AI apps edit projects (MCP)**.
2. Turn on **Cloudflare Worker relay** and paste the worker address (the URL above).
3. Copy the **address for AI apps**:
   `https://absentmotion-relay.<account>.workers.dev/mcp?device=phone&token=<token>`
   and give it to the AI app as a remote MCP server URL (the token may also be sent
   as an `Authorization: Bearer <token>` header instead of the query parameter).

## How it works

- The phone long-polls `GET /poll` (with your token) every ~25 seconds.
- An AI app calls `POST /mcp`; the worker queues the JSON-RPC message in a Durable
  Object and waits (up to 115 s).
- The phone receives it on the next poll, runs it locally, and posts the reply to
  `POST /result`; the worker returns that reply to the AI app.
- A project that is open in the editor still cannot be changed by the AI app.
