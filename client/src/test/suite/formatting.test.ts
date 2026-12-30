import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Formatting tests', () => {
	const timeout = 20000;

	test('Formatting badly indented code produces text edits', async () => {
		const docUri = getDocUri('formatting.mvel');
		await activate(docUri);
		const edits = await waitForResult<vscode.TextEdit[]>(
			'vscode.executeFormatDocumentProvider', [docUri, { tabSize: 4, insertSpaces: true }]
		);
		assert.ok(edits.length > 0, 'Expected formatting edits for badly indented code');
	}).timeout(timeout);

	test('Range formatting produces text edits', async () => {
		const docUri = getDocUri('formatting.mvel');
		await activate(docUri);
		const range = new vscode.Range(new vscode.Position(2, 0), new vscode.Position(7, 0));
		const edits = await waitForResult<vscode.TextEdit[]>(
			'vscode.executeFormatRangeProvider', [docUri, range, { tabSize: 4, insertSpaces: true }]
		);
		assert.ok(edits.length > 0, 'Expected range formatting edits');
	}).timeout(timeout);
});
