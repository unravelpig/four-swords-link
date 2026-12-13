// Four Swords rooms: one Durable Object per room code relays messages
// between up to 4 players (slot 0 = host). Binary frames (inputs, hashes) and
// JSON text frames are forwarded verbatim to every other player; the room
// itself only manages seats and the roster.
import { DurableObject } from "cloudflare:workers";

const MAX_PLAYERS = 4;
const PROTOCOL = 1;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const m = url.pathname.match(/^\/room\/([A-Z0-9]{4,8})$/);
    if (m) {
      if (request.headers.get("Upgrade") !== "websocket") {
        return new Response("Expected WebSocket", { status: 426 });
      }
      const stub = env.ROOMS.get(env.ROOMS.idFromName(m[1]));
      return stub.fetch(request);
    }
    if (url.pathname === "/") {
      return new Response("fourswords-rooms ok (protocol " + PROTOCOL + ")\n");
    }
    return new Response("Not found", { status: 404 });
  },
};

export class Room extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ka", "ka"));
  }

  players() {
    const out = [];
    for (const ws of this.ctx.getWebSockets()) {
      const a = ws.deserializeAttachment();
      if (a && a.slot !== undefined && ws.readyState === WebSocket.OPEN) out.push({ ws, a });
    }
    return out;
  }

  roster() {
    return this.players()
      .map(({ a }) => ({ slot: a.slot, name: a.name, sha: a.sha }))
      .sort((x, y) => x.slot - y.slot);
  }

  broadcastRoster() {
    const players = this.roster();
    const started = this.started || false;
    for (const { ws, a } of this.players()) {
      ws.send(JSON.stringify({ t: "roster", players, you: a.slot, started }));
    }
  }

  reject(server, message) {
    server.accept();
    server.send(JSON.stringify({ t: "error", message }));
    server.close(4000, "rejected");
  }

  async fetch(request) {
    const url = new URL(request.url);
    const create = url.searchParams.get("create") === "1";
    const name = (url.searchParams.get("name") || "Jugador").slice(0, 16);
    const sha = (url.searchParams.get("sha") || "").slice(0, 40);
    const proto = parseInt(url.searchParams.get("v") || "0", 10);
    const pair = new WebSocketPair();
    const [client, server] = Object.values(pair);

    if (this.started === undefined) {
      this.started = (await this.ctx.storage.get("started")) || false;
    }
    const current = this.players();
    if (current.length === 0 && this.started) {
      this.started = false;
      await this.ctx.storage.put("started", false);
    }

    if (proto !== PROTOCOL) {
      this.reject(server, "Versión de la app distinta. Actualizad todos a la misma.");
    } else if (create && current.length > 0) {
      this.reject(server, "Ese código de sala ya está en uso. Prueba otra vez.");
    } else if (!create && current.length === 0) {
      this.reject(server, "La sala no existe. Revisa el código.");
    } else if (current.length >= MAX_PLAYERS) {
      this.reject(server, "La sala está llena (4 jugadores).");
    } else if (this.started) {
      this.reject(server, "La partida ya ha empezado.");
    } else if (current.length > 0 && this.roster()[0].sha && sha !== this.roster()[0].sha) {
      this.reject(server, "Tu ROM no es la misma que la del anfitrión.");
    } else if (this.roster().some((p) => (p.name || "").trim().toLowerCase() === name.trim().toLowerCase())) {
      this.reject(server, `Ya hay alguien llamado «${name}» en la sala. Cambia tu nombre (cada partida guardada va con el nombre).`);
    } else {
      const used = new Set(current.map(({ a }) => a.slot));
      let slot = 0;
      while (used.has(slot)) slot++;
      this.ctx.acceptWebSocket(server);
      server.serializeAttachment({ slot, name, sha });
      this.broadcastRoster();
    }
    return new Response(null, { status: 101, webSocket: client });
  }

  async webSocketMessage(ws, message) {
    const me = ws.deserializeAttachment();
    if (!me) return;
    if (typeof message === "string") {
      let msg;
      try {
        msg = JSON.parse(message);
      } catch {
        return;
      }
      if (msg.t === "ping") {
        ws.send(JSON.stringify({ t: "pong", id: msg.id }));
        return;
      }
      if (msg.t === "start") {
        if (me.slot !== 0) return;
        this.started = true;
        await this.ctx.storage.put("started", true);
      }
      msg.from = me.slot;
      const text = JSON.stringify(msg);
      for (const { ws: other } of this.players()) {
        if (other !== ws) other.send(text);
      }
      return;
    }
    for (const { ws: other } of this.players()) {
      if (other !== ws) other.send(message);
    }
  }

  async webSocketClose(ws) {
    await this.dropped(ws);
  }

  async webSocketError(ws) {
    await this.dropped(ws);
  }

  async dropped(ws) {
    const me = ws.deserializeAttachment();
    ws.serializeAttachment(null);
    try {
      ws.close(1000, "bye");
    } catch {}
    if (!me) return;
    const left = JSON.stringify({ t: "left", slot: me.slot, name: me.name });
    const rest = this.players();
    for (const { ws: other } of rest) other.send(left);
    if (rest.length === 0) {
      this.started = false;
      await this.ctx.storage.put("started", false);
    } else if (!this.started) {
      this.broadcastRoster();
    }
  }
}
