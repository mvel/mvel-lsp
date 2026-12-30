import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Hover tests', () => {
	const timeout = 20000;

	test('Hover on a field shows type information', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const hovers = await waitForResult<vscode.Hover[]>(
			'vscode.executeHoverProvider', [docUri, new vscode.Position(11, 20)]
		);
		assert.ok(hovers.length > 0, 'Expected at least one hover result');
		const content = hovers[0].contents;
		assert.ok(content.length > 0, 'Expected hover to have content');
	}).timeout(timeout);

	test('Hover on a method shows signature', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const hovers = await waitForResult<vscode.Hover[]>(
			'vscode.executeHoverProvider', [docUri, new vscode.Position(23, 18)]
		);
		assert.ok(hovers.length > 0, 'Expected at least one hover result');
	}).timeout(timeout);

	test('Hover on whitespace returns empty', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		// Line 1 is a blank line in types.mvel
		const hovers = await vscode.commands.executeCommand<vscode.Hover[]>(
			'vscode.executeHoverProvider', docUri, new vscode.Position(1, 0)
		);
		assert.ok(!hovers || hovers.length === 0 || hovers.every(h => h.contents.length === 0),
			'Expected no hover content on whitespace');
	}).timeout(timeout);
});
