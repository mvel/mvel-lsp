import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Workspace symbol tests', () => {
	const timeout = 20000;

	test('Workspace symbols finds symbols across files', async () => {
		await activate(getDocUri('types.mvel'));
		await vscode.workspace.openTextDocument(getDocUri('rename-target.mvel'));

		const symbols = await waitForResult<vscode.SymbolInformation[]>(
			'vscode.executeWorkspaceSymbolProvider', [''],
			(s: vscode.SymbolInformation[]) => s != null && s.length >= 2
		);
		assert.ok(symbols.length >= 2, `Expected symbols from multiple files, got ${symbols.length}`);
		const names = symbols.map(s => s.name);
		assert.ok(names.includes('Patient'), 'Expected Patient class in workspace symbols');
	}).timeout(timeout);
});
