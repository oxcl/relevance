// Imported first: the engine reads its work directory at load time, and stdout belongs to the MCP protocol.
import { homedir } from 'node:os';
import { join } from 'node:path';

export const HOME = process.env.RELEVANCE_AGENT_HOME || join(homedir(), '.relevance', 'agent');
process.env.RELEVANCE_WORK = join(HOME, 'work');

const write = process.stdout.write.bind(process.stdout);
export const send = (msg: unknown) => void write(JSON.stringify(msg) + '\n');
process.stdout.write = ((chunk: any, ...rest: any[]) => process.stderr.write(chunk, ...rest)) as typeof process.stdout.write;
