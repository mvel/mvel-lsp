import { execFile } from 'child_process';
import * as path from 'path';

/** The oldest Java that the language server runs on. */
const OLDEST_JAVA = 17;

/** The java of the first home that is set, or else the one of the path. */
export function javaExecutable(homes: (string | undefined)[]): string {
	const home = homes.find((candidate) => candidate);
	return home ? path.join(home, 'bin', 'java') : 'java';
}

/** 17 of `openjdk version "17.0.2"`, 8 of `java version "1.8.0_392"`. */
export function majorVersion(output: string): number | undefined {
	const version = /version "(?:1\.)?(\d+)/.exec(output);
	return version ? Number(version[1]) : undefined;
}

/** Why the language server cannot run with a java, in words for the user, or undefined if it can. */
export function problemWith(executable: string): Promise<string | undefined> {
	return new Promise((resolve) => {
		execFile(executable, ['-version'], { timeout: 20000 }, (error, stdout, stderr) => {
			const version = majorVersion(stderr + stdout);
			if (version !== undefined && version < OLDEST_JAVA) {
				resolve(`MVEL needs Java ${OLDEST_JAVA} or later, but '${executable}' is Java ${version}.`);
			} else if (error && !error.killed) {
				resolve(`MVEL needs Java ${OLDEST_JAVA} or later, but '${executable}' cannot be run.`);
			} else {
				resolve(undefined); // a slow or an unusual java gets its chance
			}
		});
	});
}
