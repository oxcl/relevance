// Talk to the built MCP server: bun scripts/mcp-call.ts '<tool>' '<json args>' ['<tool>' '<json args>' …]
import { spawn } from 'node:child_process';
const p = spawn('node', [process.env.MCP || 'app/public/relevance-mcp.mjs', ...(process.env.REPO ? ['--repo', process.env.REPO] : [])], { stdio: ['pipe', 'pipe', process.env.VERBOSE ? 'inherit' : 'ignore'] });
let buf = '';
let id = 0;
const waiting = new Map<number, (v: any) => void>();
p.stdout.on('data', (d) => {
  buf += d;
  for (let i; (i = buf.indexOf('\n')) >= 0; buf = buf.slice(i + 1)) {
    const m = JSON.parse(buf.slice(0, i));
    waiting.get(m.id)?.(m.result ?? m.error);
  }
});
const rpc = (method: string, params: any) => new Promise<any>((r) => (waiting.set(++id, r), p.stdin.write(JSON.stringify({ jsonrpc: '2.0', id, method, params }) + '\n')));
const init = await rpc('initialize', { protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 'try', version: '1' } });
console.log(init.serverInfo, (await rpc('tools/list', {})).tools.length, 'tools');
const argv = process.argv.slice(2);
for (let i = 0; i < argv.length; i += 2) {
  const t = Date.now();
  let r = await rpc('tools/call', { name: argv[i], arguments: JSON.parse(argv[i + 1] || '{}') });
  for (let job; (job = r.content?.[0]?.text?.match(/^Still running\. Call wait with job "([^"]+)"/)?.[1]); ) r = await rpc('tools/call', { name: 'wait', arguments: { job } });
  console.log(`\n### ${argv[i]} ${argv[i + 1] || ''} (${((Date.now() - t) / 1000).toFixed(1)} s)${r.isError ? ' ERROR' : ''}`);
  for (const c of r.content || [r]) if (c.type === 'image') await Bun.write(`${process.env.OUT || '.'}/${argv[i]}-${i}.png`, Buffer.from(c.data, 'base64'));
  else console.log(c.text ?? JSON.stringify(c).slice(0, 300));
}
p.stdin.end();
