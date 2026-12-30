import * as vscode from 'vscode';
import * as path from 'path';

export async function activate(docUri: vscode.Uri) {
	const ext = vscode.extensions.getExtension('mvel.vscode-extension-mvel3-editor')!;
	const { ready } = await ext.activate();
	await ready;
	const doc = await vscode.workspace.openTextDocument(docUri);
	await vscode.window.showTextDocument(doc);
}

export async function waitForDiagnostics(
	docUri: vscode.Uri,
	predicate: (diagnostics: vscode.Diagnostic[]) => boolean = (d) => d.length > 0,
	timeout = 15000
): Promise<vscode.Diagnostic[]> {
	const start = Date.now();
	while (Date.now() - start < timeout) {
		const diagnostics = vscode.languages.getDiagnostics(docUri);
		if (predicate(diagnostics)) {
			return diagnostics;
		}
		await sleep(100);
	}
	const final = vscode.languages.getDiagnostics(docUri);
	if (predicate(final)) {
		return final;
	}
	throw new Error(`waitForDiagnostics timed out after ${timeout}ms (found ${final.length} diagnostics)`);
}

export async function waitForResult<T>(
	command: string,
	args: unknown[],
	predicate: (result: T) => boolean = (r) => r != null && (!(r instanceof Array) || r.length > 0),
	timeout = 15000
): Promise<T> {
	const start = Date.now();
	while (Date.now() - start < timeout) {
		const result = await vscode.commands.executeCommand<T>(command, ...args);
		if (predicate(result)) {
			return result;
		}
		await sleep(100);
	}
	const final = await vscode.commands.executeCommand<T>(command, ...args);
	if (predicate(final)) {
		return final;
	}
	throw new Error(`waitForResult(${command}) timed out after ${timeout}ms`);
}

function sleep(ms: number): Promise<void> {
	return new Promise(resolve => setTimeout(resolve, ms));
}

export const getDocPath = (p: string) => {
	return path.resolve(__dirname, '../../../src/testFixture', p);
};
export const getDocUri = (p: string) => {
	return vscode.Uri.file(getDocPath(p));
};
