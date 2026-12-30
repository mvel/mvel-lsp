import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate } from './helper';

suite('Inlay hint tests', () => {
	const timeout = 20000;

	test('Inlay hints request completes without error', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const fullRange = new vscode.Range(new vscode.Position(0, 0), new vscode.Position(100, 0));
		const hints = await vscode.commands.executeCommand<vscode.InlayHint[]>(
			'vscode.executeInlayHintProvider', docUri, fullRange
		);
		assert.ok(hints !== undefined, 'Expected inlay hints response (possibly empty)');
	}).timeout(timeout);
});
