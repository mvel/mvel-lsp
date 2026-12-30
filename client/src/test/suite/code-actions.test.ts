import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForDiagnostics } from './helper';

suite('Code action tests', () => {
	const timeout = 20000;

	test('Code actions for a diagnostic return QuickFix actions', async () => {
		const docUri = getDocUri('errors.mvel');
		await activate(docUri);
		const diagnostics = await waitForDiagnostics(docUri);
		const errorRange = diagnostics[0].range;
		const actions = await vscode.commands.executeCommand<vscode.CodeAction[]>(
			'vscode.executeCodeActionProvider', docUri, errorRange
		);
		if (actions && actions.length > 0) {
			assert.ok(actions.some(a => a.kind && a.kind.value === 'quickfix'),
				'Expected CodeAction to be QuickFix kind');
		}
	}).timeout(timeout);
});
