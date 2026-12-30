import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Document symbol tests', () => {
	const timeout = 20000;

	test('Document symbols returns class, field, and method symbols', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const symbols = await waitForResult<vscode.DocumentSymbol[]>(
			'vscode.executeDocumentSymbolProvider', [docUri]
		);
		assert.ok(symbols.length > 0, 'Expected document symbols');
		const classSymbol = symbols.find(s => s.kind === vscode.SymbolKind.Class);
		assert.ok(classSymbol, 'Expected a Class symbol');
		assert.ok(classSymbol!.children.length > 0, 'Expected class to have child symbols');
	}).timeout(timeout);
});
