import * as assert from 'assert';
import * as fs from 'fs';
import * as os from 'os';
import * as path from 'path';
import { javaExecutable, majorVersion, problemWith } from '../../java';

/** What the user is told if the language server cannot start. Runs without VS Code. */
suite('Java for the language server', () => {
	test('The version is read from what java -version prints', () => {
		assert.strictEqual(majorVersion('openjdk version "21.0.2" 2024-01-16\nOpenJDK Runtime Environment'), 21);
		assert.strictEqual(majorVersion('Picked up JAVA_TOOL_OPTIONS: -Xmx1g\nopenjdk version "17" 2021-09-14'), 17);
		assert.strictEqual(majorVersion('java version "1.8.0_392"'), 8);
		assert.strictEqual(majorVersion('openjdk version "27-ea" 2026-09-15'), 27);
		assert.strictEqual(majorVersion('something else'), undefined);
	});

	test('The first home that is set is used, or else the java of the path', () => {
		assert.strictEqual(javaExecutable([undefined, '', '/jdk', '/other']), path.join('/jdk', 'bin', 'java'));
		assert.strictEqual(javaExecutable([undefined, '']), 'java');
	});

	test('A java that is not there is a problem that names it', async () => {
		const missing = path.join(os.tmpdir(), 'no-such-jdk', 'bin', 'java');
		const problem = await problemWith(missing);
		assert.ok(problem?.includes(missing) && problem.includes('Java 17'), problem);
	});

	test('The java of the path is no problem', async () => {
		assert.strictEqual(await problemWith('java'), undefined);
	});

	(process.platform === 'win32' ? test.skip : test)('A java that is too old is a problem', async () => {
		const folder = fs.mkdtempSync(path.join(os.tmpdir(), 'mvel-'));
		try {
			const old = path.join(folder, 'java');
			fs.writeFileSync(old, '#!/bin/sh\necho \'java version "1.8.0_392"\' >&2\n', { mode: 0o755 });
			const problem = await problemWith(old);
			assert.ok(problem?.includes('Java 8'), problem);
		} finally {
			fs.rmSync(folder, { recursive: true });
		}
	});
});
