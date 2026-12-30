import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Document highlight tests', () => {
	const timeout = 20000;

	test('Document highlight on a variable highlights all occurrences', async () => {
		const docUri = getDocUri('rename-target.mvel');
		await activate(docUri);
		const highlights = await waitForResult<vscode.DocumentHighlight[]>(
			'vscode.executeDocumentHighlights', [docUri, new vscode.Position(4, 12)]
		);
		assert.ok(highlights.length >= 4, `Expected at least 4 highlights for 'total', got ${highlights.length}`);
	}).timeout(timeout);
});
