// Files, downloads and processes on the user's machine.
import { spawn } from 'node:child_process';
import { createHash } from 'node:crypto';
import { closeSync, createReadStream, existsSync, mkdirSync, openSync, readFileSync, readSync, renameSync, rmSync, statSync, writeFileSync, chmodSync } from 'node:fs';
import { delimiter, dirname, join, resolve, sep } from 'node:path';
import { inflateRawSync } from 'node:zlib';
import { HOME } from './env';
import { download } from '../engine/util';
import { KOTLIN, TOOLS, type Tool } from './tools';

export type Log = (line: string) => void;

export function exec(cmd: string, args: string[], opts: { cwd?: string; log?: Log; input?: string; timeout?: number } = {}): Promise<{ code: number; out: Buffer; text: string }> {
  return new Promise((done, reject) => {
    const p = spawn(cmd, args, { cwd: opts.cwd, stdio: ['pipe', 'pipe', 'pipe'], timeout: opts.timeout });
    const out: Buffer[] = [];
    let err = '';
    p.stdout.on('data', (d: Buffer) => {
      out.push(d);
      opts.log?.(d.toString());
    });
    p.stderr.on('data', (d: Buffer) => {
      err += d;
      opts.log?.(d.toString());
    });
    p.on('error', (e: any) => reject(e.code === 'ENOENT' ? new Error(`"${cmd}" is not installed or not on PATH`) : e));
    p.on('close', (code) => {
      const b = Buffer.concat(out);
      done({ code: code ?? 1, out: b, text: (b.toString() + err).replace(/^Picked up .*\n/gm, '') });
    });
    p.stdin.on('error', () => {});
    p.stdin.end(opts.input);
  });
}

const sha256 = (file: string) =>
  new Promise<string>((ok, no) => {
    const h = createHash('sha256');
    createReadStream(file).on('data', (d) => h.update(d)).on('end', () => ok(h.digest('hex'))).on('error', no);
  });

export async function fetchTool(t: Tool, log?: Log): Promise<string> {
  const file = join(HOME, 'tools', t.file);
  if (existsSync(file)) return file;
  log?.(`Downloading ${t.file}\n`);
  const tmp = `${file}.${process.pid}.part`;
  await download(t.url, tmp);
  const got = await sha256(tmp);
  if (got !== t.sha256) {
    rmSync(tmp);
    throw new Error(`${t.file} doesn't match its expected checksum and was discarded`);
  }
  renameSync(tmp, file);
  return file;
}

export async function java(args: string[], opts: Parameters<typeof exec>[2] = {}) {
  const bin = process.env.JAVA_HOME ? join(process.env.JAVA_HOME, 'bin', 'java') : 'java';
  return exec(bin, args, opts);
}
export async function javaVersion(): Promise<number> {
  const r = await java(['-version']).catch(() => null);
  return Number(r?.text.match(/version "(?:1\.)?(\d+)/)?.[1] || 0);
}
export async function needJava() {
  const v = await javaVersion();
  if (v < 17) throw new Error(`Java 17 or newer is required (${v ? `found ${v}` : 'none found'}). Ask the user to install a JDK, e.g. Temurin 21, then try again.`);
}

/** Minimal unzip, so nothing besides Java and Node is needed. Refuses entries that escape the folder. */
export function unzip(zip: string, dest: string, only?: (name: string) => boolean) {
  const fd = openSync(zip, 'r');
  try {
    const at = (pos: number, len: number) => {
      const b = Buffer.alloc(len);
      readSync(fd, b, 0, len, pos);
      return b;
    };
    const size = statSync(zip).size;
    const tail = at(Math.max(0, size - 66000), Math.min(size, 66000));
    const e = tail.lastIndexOf(Buffer.from([0x50, 0x4b, 5, 6]));
    if (e < 0) throw new Error(`${zip} is not a zip file`);
    const cd = at(tail.readUInt32LE(e + 16), tail.readUInt32LE(e + 12));
    const root = resolve(dest) + sep;
    for (let p = 0; p + 46 <= cd.length && cd.readUInt32LE(p) === 0x02014b50; ) {
      const n = cd.readUInt16LE(p + 28);
      const name = cd.toString('utf8', p + 46, p + 46 + n);
      const method = cd.readUInt16LE(p + 10);
      const mode = cd.readUInt32LE(p + 38) >>> 16;
      const csize = cd.readUInt32LE(p + 20);
      const off = cd.readUInt32LE(p + 42);
      p += 46 + n + cd.readUInt16LE(p + 30) + cd.readUInt16LE(p + 32);
      if (name.endsWith('/') || (only && !only(name))) continue;
      const target = resolve(dest, name);
      if (!target.startsWith(root)) throw new Error(`Unsafe path in archive: ${name}`);
      const lh = at(off, 30);
      const data = at(off + 30 + lh.readUInt16LE(26) + lh.readUInt16LE(28), csize);
      mkdirSync(dirname(target), { recursive: true });
      writeFileSync(target, method === 8 ? inflateRawSync(data) : data);
      if (mode & 0o111) chmodSync(target, 0o755);
    }
  } finally {
    closeSync(fd);
  }
}

export async function jadx(apk: string, out: string, log: Log) {
  const dir = join(HOME, 'tools', 'jadx-1.5.7');
  if (!existsSync(join(dir, 'lib'))) {
    const zip = await fetchTool(TOOLS.jadx, log);
    unzip(zip, `${dir}.part`);
    renameSync(`${dir}.part`, dir);
    rmSync(zip);
  }
  // jadx exits non-zero when single methods can't be decompiled; the rest is still useful
  await java(['-Xmx4g', '-cp', join(dir, 'lib', '*'), 'jadx.cli.JadxCLI', '--no-res', '--show-bad-code', '-q', '-ds', out, apk], { log });
  if (!existsSync(out)) throw new Error('jadx produced no sources');
}

export async function kotlinc(src: string, classpath: string[], jar: string, log: Log) {
  const jars: string[] = [];
  for (const t of KOTLIN) jars.push(await fetchTool(t, log));
  const stdlib = jars.find((j) => j.includes('kotlin-stdlib'))!;
  const r = await java(['-cp', jars.join(delimiter), 'org.jetbrains.kotlin.cli.jvm.K2JVMCompiler', '-no-stdlib', '-no-reflect', '-Xskip-prerelease-check', '-jvm-target', '17', '-cp', [stdlib, ...classpath].join(delimiter), '-d', jar, src], { log });
  if (r.code !== 0) throw new Error(`The patch doesn't compile:\n${r.text.replaceAll(dirname(src), 'patch').split('\n').filter((l) => !/^warning:/.test(l)).join('\n').slice(0, 5000)}`);
}

export async function adbPath(log?: Log): Promise<string> {
  const exe = process.platform === 'win32' ? 'adb.exe' : 'adb';
  const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT;
  if (sdk && existsSync(join(sdk, 'platform-tools', exe))) return join(sdk, 'platform-tools', exe);
  if (await exec('adb', ['version']).then((r) => r.code === 0, () => false)) return 'adb';
  const own = join(HOME, 'tools', 'platform-tools', exe);
  if (!existsSync(own)) {
    const os = process.platform === 'win32' ? 'windows' : process.platform === 'darwin' ? 'darwin' : 'linux';
    log?.('Downloading adb from Google\n');
    const zip = join(HOME, 'tools', 'platform-tools.zip');
    await download(`https://dl.google.com/android/repository/platform-tools-latest-${os}.zip`, zip);
    unzip(zip, join(HOME, 'tools'));
    rmSync(zip);
  }
  if (!(await exec(own, ['version']).then((r) => r.code === 0, () => false)))
    throw new Error("Google's adb doesn't run on this system (NixOS, for example, needs its own build). Install adb with the system's package manager, or set ANDROID_HOME to an Android SDK, and restart the MCP server.");
  return own;
}

export const readJson = <T>(p: string): T | null => (existsSync(p) ? JSON.parse(readFileSync(p, 'utf8')) : null);
export const writeJson = (p: string, v: unknown) => (mkdirSync(dirname(p), { recursive: true }), writeFileSync(p, JSON.stringify(v, null, 2) + '\n'));
