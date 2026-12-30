import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Rename tests', () => {
	const timeout = 20000;

	test('Prepare rename on a variable returns its range and text', async () => {
		const docUri = getDocUri('rename-target.mvel');
		await activate(docUri);
		const result = await waitForResult<vscode.Range>(
			'vscode.prepareRename', [docUri, new vscode.Position(4, 12)]
		);
		assert.ok(result, 'Expected prepare rename to return a range');
	}).timeout(timeout);

	test('Execute rename on a variable updates all usages', async () => {
		const docUri = getDocUri('rename-target.mvel');
		await activate(docUri);
		const edit = await waitForResult<vscode.WorkspaceEdit>(
			'vscode.executeDocumentRenameProvider', [docUri, new vscode.Position(4, 12), 'sum']
		);
		assert.ok(edit, 'Expected rename to return a WorkspaceEdit');
		const edits = edit.get(docUri);
		assert.ok(edits.length >= 4, `Expected at least 4 text edits for rename, got ${edits.length}`);
	}).timeout(timeout);
});
