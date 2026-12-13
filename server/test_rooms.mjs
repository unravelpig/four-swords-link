// 4 simulated players: create room, join, relay binary inputs, measure RTT.
const BASE = process.argv[2];
if (!BASE) { console.error("usage: node test_rooms.mjs wss://<your-worker>.<your-subdomain>.workers.dev"); process.exit(1); }
const code = "T" + Math.random().toString(36).slice(2, 6).toUpperCase();
const open = (name, create, sha = "abc") => new Promise((res, rej) => {
  const ws = new WebSocket(`${BASE}/room/${code}?name=${name}&sha=${sha}&v=1${create ? "&create=1" : ""}`);
  ws.binaryType = "arraybuffer"; ws.msgs = [];
  ws.onmessage = e => ws.msgs.push(e.data);
  ws.onopen = () => setTimeout(() => res(ws), 300); ws.onerror = rej;
});
const sleep = ms => new Promise(r => setTimeout(r, ms));
const host = await open("Host", true);
const bad = await open("Malo", false, "zzz"); await sleep(400);
console.log("sha distinta ->", bad.msgs.map(String));
const ps = [host, await open("P2", false), await open("P3", false), await open("P4", false)];
await sleep(500);
const roster = JSON.parse([...ps[3].msgs].reverse().find(m => typeof m === "string" && m.includes("roster")));
console.log("roster:", roster.players.map(p => `${p.slot}:${p.name}`).join(" "), "you", roster.you);
const extra = await open("P5", false); await sleep(400); console.log("quinto ->", extra.msgs.map(String));
// RTT host->server->P2->server->host
let t0; const rtts = [];
ps[1].onmessage = e => { if (typeof e.data !== "string") ps[1].send(e.data); };
host.onmessage = e => { if (typeof e.data !== "string") rtts.push(performance.now() - t0); };
for (let i = 0; i < 20; i++) { t0 = performance.now(); host.send(new Uint8Array([1, 0, i, 0, 0, 0, 0, 0])); await sleep(100); }
rtts.sort((a, b) => a - b);
console.log(`RTT jugador->jugador (vía servidor): mediana ${rtts[10].toFixed(1)} ms, min ${rtts[0].toFixed(1)} ms`);
ps[3].msgs.length = 0; ps[1].close(); await sleep(500);
console.log("al salir P2 ->", ps[3].msgs.filter(m => typeof m === "string").map(String).join(" | ").slice(0, 160));
ps.forEach(w => w.close()); process.exit(0);
