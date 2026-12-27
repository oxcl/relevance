// The user's phone or emulator, through adb.
import { adbPath, exec } from './local';

export interface DeviceArgs {
  action: string;
  serial?: string;
  package?: string;
  apk?: string;
  x?: number;
  y?: number;
  x2?: number;
  y2?: number;
  text?: string;
  key?: string;
  lines?: number;
}
type Content = { type: 'text'; text: string } | { type: 'image'; data: string; mimeType: string };
const text = (t: string): Content[] => [{ type: 'text', text: t }];

export async function devices() {
  const r = await exec(await adbPath(), ['devices', '-l']);
  return r.text.split('\n').slice(1).map((l) => l.match(/^(\S+)\s+(\S+)\s*(.*)$/)).filter((m): m is RegExpMatchArray => !!m && !m[0].startsWith('*')).map((m) => ({ serial: m[1], state: m[2], info: m[3] }));
}

/** Turn a uiautomator dump into one short line per meaningful element. */
export function summarizeUi(xml: string): string {
  const dec = (s: string) => s.replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&#10;/g, ' ').replace(/&amp;/g, '&');
  const out: string[] = [];
  for (const [, a] of xml.matchAll(/<node\b([^>]*)>/g)) {
    const g = (k: string) => dec(a.match(new RegExp(`(?:^|\\s)${k}="([^"]*)"`))?.[1] || '');
    const b = g('bounds').match(/-?\d+/g)?.map(Number);
    const label = g('text') || g('content-desc');
    const id = g('resource-id').replace(/^.*:id\//, '');
    const flags = ['clickable', 'checked', 'scrollable', 'focused'].filter((f) => g(f) === 'true');
    if (!b || (!label && !flags.length)) continue;
    out.push(`(${Math.round((b[0] + b[2]) / 2)},${Math.round((b[1] + b[3]) / 2)}) ${g('class').split('.').pop()}${id ? ` #${id}` : ''}${label ? ` ${JSON.stringify(label.slice(0, 120))}` : ''}${flags.length ? ` [${flags.join(' ')}]` : ''}`);
  }
  return out.join('\n') || 'No visible elements found.';
}

/** `adb shell` runs its arguments through a shell on the device, so everything variable is checked or quoted. */
const quote = (s: string) => `'${s.replace(/'/g, `'\\''`)}'`;
const num = (n: unknown) => {
  if (!Number.isFinite(n)) throw new Error('This action needs coordinates');
  return String(Math.round(n as number));
};

export async function device(a: DeviceArgs): Promise<Content[]> {
  const adb = await adbPath();
  const list = await devices();
  if (a.action === 'list') return text(list.length ? list.map((d) => `${d.serial}  ${d.state}  ${d.info}`).join('\n') : 'No device connected. Ask the user to enable USB debugging and plug in a phone, or to start an emulator.');
  const ready = list.filter((d) => d.state === 'device');
  const d = a.serial ? ready.find((x) => x.serial === a.serial) : ready[0];
  if (!d) throw new Error(a.serial ? `Device ${a.serial} isn't connected` : list.length ? `The connected device is ${list[0].state}. Ask the user to accept the USB debugging prompt.` : 'No device connected. Ask the user to plug in a phone with USB debugging enabled, or to start an emulator.');
  if (!a.serial && ready.length > 1) throw new Error(`Several devices are connected, pass serial: ${ready.map((x) => x.serial).join(', ')}`);
  const run = async (args: string[], allowFail = false, minutes = 2) => {
    const start = Date.now();
    const r = await exec(adb, ['-s', d.serial, ...args], { timeout: minutes * 60_000 });
    if (r.code !== 0 && Date.now() - start >= minutes * 60_000 - 500) throw new Error(`The device did not finish "${args[0]}" within ${minutes} minutes. Check that it is unlocked and not busy, then try again.`);
    if (r.code !== 0 && !allowFail) throw new Error(r.text.trim() || `adb ${args[0]} failed`);
    return r;
  };
  const pkg = () => {
    if (!a.package || !/^[\w.]+$/.test(a.package)) throw new Error('This action needs a package name');
    return a.package;
  };
  /** What the user sees: "package/activity", or the name of a dialog. */
  const front = async () => (await run(['shell', 'dumpsys', 'window'], true)).text.match(/mCurrentFocus=Window\{\S+ \S+ ([^}]+)\}/)?.[1] || '';
  const settle = () => new Promise((r) => setTimeout(r, 600));
  switch (a.action) {
    case 'install': {
      if (!a.apk) throw new Error('This action needs an apk path');
      const r = await run(['install', '-r', a.apk], true, 15);
      if (/INSTALL_FAILED_UPDATE_INCOMPATIBLE|signatures do not match/i.test(r.text)) {
        const name = r.text.match(/package ([\w.]+)/i)?.[1];
        if (name && (await run(['shell', 'pm', 'list', 'packages', '-s', name], true)).text.split(/\s+/).includes(`package:${name}`))
          throw new Error(`${name} came with this device, so a build with the same package name can't replace it, and uninstalling doesn't remove it. Give the build another package name (for Google apps, the MicroG or GmsCore support patch does that), or use a device without the app.`);
        throw new Error('The app is already installed with a different signature. Uninstalling it deletes its data on this device, so ask the user first, then use action "uninstall".');
      }
      if (!/Success/.test(r.text)) throw new Error(r.text.trim());
      return text('Installed.');
    }
    case 'uninstall':
      return text((await run(['uninstall', pkg()], true)).text.trim());
    case 'launch':
      await run(['logcat', '-c'], true);
      if (!(await run(['shell', 'pm', 'path', pkg()], true)).text.includes('package:')) throw new Error(`${pkg()} is not installed on this device. Install it first.`);
      await run(['shell', 'monkey', '-p', pkg(), '-c', 'android.intent.category.LAUNCHER', '1']);
      // slow devices need a while to start the process; a crash shows up in the crash log
      for (const end = Date.now() + 30_000; Date.now() < end; ) {
        await new Promise((r) => setTimeout(r, 2500));
        const running = Boolean((await run(['shell', 'pidof', pkg()], true)).text.trim());
        if ((await run(['logcat', '-d', '-b', 'crash', '-t', '80'], true)).text.includes(pkg())) return text('The app crashed on launch. Read the log.');
        const top = running ? await front() : '';
        if (top.startsWith(`${pkg()}/`)) return text('Launched and running.');
      }
      {
        const running = Boolean((await run(['shell', 'pidof', pkg()], true)).text.trim());
        const top = (await front()) || 'nothing Relevance recognises';
        return text(`${running ? 'The app runs, but it is not on screen' : 'The app is not running, and no crash was recorded'}. In front is: ${top}. A dialog may be in the way, or the app opened something else and closed itself (Google apps without MicroG do that). Take a screenshot.`);
      }
    case 'stop':
      await run(['shell', 'am', 'force-stop', pkg()]);
      return text('Stopped.');
    case 'screenshot':
      return [{ type: 'image', data: (await run(['exec-out', 'screencap', '-p'])).out.toString('base64'), mimeType: 'image/png' }];
    case 'ui':
      await run(['shell', 'uiautomator', 'dump', '/sdcard/relevance-ui.xml']);
      return text(summarizeUi((await run(['exec-out', 'cat', '/sdcard/relevance-ui.xml'])).text));
    case 'tap':
      await run(['shell', 'input', 'tap', num(a.x), num(a.y)]);
      return await settle(), text('Tapped.');
    case 'swipe':
      await run(['shell', 'input', 'swipe', num(a.x), num(a.y), num(a.x2), num(a.y2), '300']);
      return await settle(), text('Swiped.');
    case 'type':
      await run(['shell', 'input', 'text', quote((a.text || '').replace(/ /g, '%s'))]);
      return await settle(), text('Typed.');
    case 'key':
      if (!/^\w+$/.test(a.key || '')) throw new Error('This action needs a key such as BACK, HOME or ENTER');
      await run(['shell', 'input', 'keyevent', a.key!]);
      return await settle(), text('Pressed.');
    case 'log': {
      const pid = a.package ? (await run(['shell', 'pidof', pkg()], true)).text.trim().split(/\s+/)[0] : '';
      const n = String(Math.min(Math.max(1, Math.round(a.lines || 150)), 1000));
      const app = pid ? (await run(['logcat', '-d', '-t', n, `--pid=${pid}`], true)).text : '';
      const crash = (await run(['logcat', '-d', '-b', 'crash', '-t', '80'], true)).text;
      // why Android itself stopped it: not responding, killed, or missing Google Play
      const system = a.package
        ? (await run(['logcat', '-d', '-t', '4000', 'ActivityManager:I', 'ActivityTaskManager:I', 'GooglePlayServicesUtil:W', '*:S'], true)).text
            .split('\n')
            .filter((l) => l.includes(a.package!) && /ANR in|Killing|has died|Force finishing|timeout|requires the Google Play|Reason:/.test(l))
        : [];
      const seen = [...new Map(system.map((l) => [l.replace(/^\S+ \S+\s+\d+\s+\d+ /, ''), l])).values()].slice(-15);
      return text(`${app || 'The app is not running.'}\n--- crashes ---\n${crash}${seen.length ? `\n--- what Android reported ---\n${seen.join('\n')}` : ''}`.slice(-24_000));
    }
    default:
      throw new Error(`Unknown action ${a.action}`);
  }
}
