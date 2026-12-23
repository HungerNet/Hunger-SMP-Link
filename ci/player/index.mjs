/**
 * A player for the boot test: joins, runs /link, waits to be linked, runs /unlink, and tries
 * the console's command. After the milestones it hides its statistics. Prints the messages the server sends, with the addresses they open.
 * With `watch` it only joins and prints.
 *
 *     node ci/player/index.mjs <port> <minecraft version> <name> [watch]
 */
import { createRequire } from "node:module";

const require = createRequire(process.env.PLAYER_MODULES ?? import.meta.url);
const protocol = require("minecraft-protocol");

const [port, minecraft, username, watch] = process.argv.slice(2);
// The library names a protocol after the first version that uses it.
const version = protocol.supportedVersions.includes(minecraft) ? minecraft : minecraft.split(".").slice(0, 2).join(".");
const client = protocol.createClient({ host: "127.0.0.1", port: Number(port), username, version, auth: "offline" });
const say = (line) => process.stdout.write(`${line}\n`);
const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** The strings in a message: its text, and what clicking it opens. */
function strings(value, found = []) {
  if (typeof value === "string") found.push(value);
  else if (value && typeof value === "object") for (const child of Object.values(value)) strings(child, found);
  return found;
}

const messages = [];
client.on("system_chat", (packet) => {
  const line = strings(packet.content).join(" ");
  messages.push(line);
  say(line);
});
client.on("disconnect", (packet) => say(`disconnected: ${strings(packet.reason).join(" ")}`));
client.on("kick_disconnect", (packet) => say(`kicked: ${strings(packet.reason).join(" ")}`));
client.on("error", (error) => say(`error: ${error.message}`));

async function until(text) {
  while (!messages.some((line) => line.includes(text))) await wait(100);
  await wait(2500); // the mod's pause between two commands
}

client.once("position", async (packet) => {
  client.write("teleport_confirm", { teleportId: packet.teleportId });
  say("joined");
  if (watch) return;
  await wait(2000);
  client.write("chat_command", { command: "link" });
  await until("Linked to");
  client.write("chat_command", { command: "unlink" });
  await until("isn't linked to HungerNet anymore");
  const before = messages.length;
  client.write("chat_command", { command: "smplink status" });
  await wait(2000);
  const answer = messages.slice(before).join(" ");
  say(/Connected|Last report/.test(answer) ? "/smplink: ANSWERED" : "/smplink: refused");
  await until("thing 4");
  client.write("chat_command", { command: "link hide" });
});
