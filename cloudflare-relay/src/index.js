export class RelayDurableObject {
  constructor() {
    this.queue = [];
    this.pollWaiter = null;
    this.pending = new Map();
    this.nextId = 1;
    this.lastPollAt = 0;
  }

  async fetch(request) {
    const url = new URL(request.url);
    const path = url.pathname;
    if (path === "/poll") return this.poll(url);
    if (path === "/result") return this.result(request);
    if (path === "/mcp") return this.mcp(request, url);
    return json({ error: "not found" }, 404);
  }

  async poll(url) {
    this.lastPollAt = Date.now();
    const item = this.queue.shift();
    if (item) return json(item);
    const item2 = await waitMs(this, 25000);
    if (!item2) return new Response(null, { status: 204 });
    return json(item2);
  }

  async result(request) {
    const body = await request.json().catch(() => null);
    if (!body || body.id == null) return json({ error: "bad result" }, 400);
    const waiter = this.pending.get(String(body.id));
    if (waiter) {
      this.pending.delete(String(body.id));
      waiter.resolve(body.response ?? "");
    }
    return json({ ok: true });
  }

  async mcp(request, url) {
    const device = url.searchParams.get("device") || "phone";
    const body = await request.text();
    if (!body.trim()) return json({ error: "empty body" }, 400);

    let msg = null;
    try { msg = JSON.parse(body); } catch {}
    if (msg && typeof msg === "object" && !Array.isArray(msg) && msg.id === undefined && typeof msg.method === "string") {
      this.queue.push({ id: "n" + this.nextId++, device, body });
      wakePoll(this);
      return new Response(null, { status: 202 });
    }

    const id = String(this.nextId++);
    const reply = new Promise((resolve) => this.pending.set(id, { resolve }));
    this.queue.push({ id, device, body });
    wakePoll(this);
    const raced = await Promise.race([
      reply,
      delay(115000).then(() => null),
    ]);
    if (raced == null) {
      this.pending.delete(id);
      this.queue = this.queue.filter((q) => q.id !== id);
      return json({
        jsonrpc: "2.0", id: null,
        error: { code: -32000, message: "The phone did not answer in time. Is AbsentMotion running with the relay on?" },
      }, 504);
    }
    return new Response(raced, {
      status: 200,
      headers: { "content-type": "application/json; charset=utf-8" },
    });
  }
}

function json(value, status = 200) {
  return Response.json(value, { status });
}
function delay(ms) {
  return new Promise((r) => setTimeout(r, ms));
}
function waitMs(self, ms) {
  return new Promise((resolve) => {
    const timer = setTimeout(() => {
      if (self.pollWaiter === resolve) self.pollWaiter = null;
      resolve(null);
    }, ms);
    self.pollWaiter = (item) => { clearTimeout(timer); self.pollWaiter = null; resolve(item); };
  });
}
function wakePoll(self) {
  if (self.pollWaiter && self.queue.length) {
    const item = self.queue.shift();
    const waiter = self.pollWaiter;
    self.pollWaiter = null;
    waiter(item);
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/health") return json({ ok: true });
    if (url.pathname === "/mcp" && request.method === "GET") {
      return new Response(JSON.stringify({ error: "use POST" }), {
        status: 405,
        headers: { "content-type": "application/json", "allow": "POST" },
      });
    }
    const token = env.MCP_TOKEN || "";
    const auth = request.headers.get("authorization") || "";
    const bearer = auth.toLowerCase().startsWith("bearer ") ? auth.slice(7).trim() : "";
    const queryToken = url.searchParams.get("token") || "";
    if (!token || (bearer !== token && queryToken !== token)) {
      return json({ error: "missing or wrong token" }, 401);
    }
    if (url.pathname === "/mcp" && request.method === "POST") {
      const raw = await request.clone().text();
      let msg = null;
      try { msg = JSON.parse(raw); } catch {}
      if (msg && typeof msg === "object" && !Array.isArray(msg) && msg.id === undefined && typeof msg.method === "string") {
        return new Response(null, { status: 202 });
      }
    }
    const id = env.RELAY.idFromName("absentmotion-relay");
    return env.RELAY.get(id).fetch(request.url, request);
  },
};

