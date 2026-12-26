import * as fs from 'fs';
import * as path from 'path';
import * as oniguruma from 'vscode-oniguruma';
import * as textmate from 'vscode-textmate';

/** The folder of the extension: the one that holds package.json. */
export const extensionRoot = path.resolve(__dirname, '../../..');

/** package.json of the extension, as VS Code reads it. */
export function manifest(): any {
	return JSON.parse(fs.readFileSync(path.join(extensionRoot, 'package.json'), 'utf8'));
}

/** A piece of a line and the scopes the grammar gives it, without the scope of the language itself. */
export interface ScopedText {
	text: string;
	scopes: string[];
}

let grammar: Promise<textmate.IGrammar> | undefined;

/** The grammar that package.json contributes for mvel3, loaded the way VS Code loads it. */
function loadGrammar(): Promise<textmate.IGrammar> {
	if (!grammar) {
		const contributed = manifest().contributes.grammars[0];
		const grammarPath = path.join(extensionRoot, contributed.path);
		const wasm = fs.readFileSync(require.resolve('vscode-oniguruma/release/onig.wasm'));
		const onigLib = oniguruma.loadWASM(wasm.buffer as ArrayBuffer).then(() => ({
			createOnigScanner: (patterns: string[]) => new oniguruma.OnigScanner(patterns),
			createOnigString: (text: string) => new oniguruma.OnigString(text)
		}));
		const registry = new textmate.Registry({
			onigLib,
			loadGrammar: async (scopeName) => scopeName === contributed.scopeName
				? textmate.parseRawGrammar(fs.readFileSync(grammarPath, 'utf8'), grammarPath)
				: null
		});
		grammar = registry.loadGrammar(contributed.scopeName).then((loaded) => {
			if (!loaded) {
				throw new Error('No grammar for ' + contributed.scopeName);
			}
			return loaded;
		});
	}
	return grammar;
}

/** The pieces of the text, line after line, with their scopes. Pieces of white space are left out. */
export async function tokenize(text: string): Promise<ScopedText[]> {
	const loaded = await loadGrammar();
	const pieces: ScopedText[] = [];
	let state = textmate.INITIAL;
	for (const line of text.split('\n')) {
		const result = loaded.tokenizeLine(line, state);
		for (const token of result.tokens) {
			const piece = line.substring(token.startIndex, token.endIndex);
			if (piece.trim().length > 0) {
				pieces.push({ text: piece, scopes: token.scopes.filter((scope) => scope !== 'source.mvel3') });
			}
		}
		state = result.ruleStack;
	}
	return pieces;
}

/**
 * The scopes of the first piece that is exactly the given text; the pieces before it can be
 * skipped by naming how many such pieces to pass over.
 */
export async function scopesOf(text: string, piece: string, occurrence = 0): Promise<string[]> {
	const pieces = (await tokenize(text)).filter((scoped) => scoped.text === piece);
	if (pieces.length <= occurrence) {
		const all = (await tokenize(text)).map((scoped) => `'${scoped.text}'`).join(' ');
		throw new Error(`'${piece}' is not a piece of its own in: ${all}`);
	}
	return pieces[occurrence].scopes;
}
