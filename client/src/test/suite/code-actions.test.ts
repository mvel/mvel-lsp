import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForDiagnostics } from './helper';

suite('Code action tests', () => {
	const timeout = 20000;

	test('Code action provider responds for a diagnostic range', async () => {
		const docUri = getDocUri('errors.mvel');
		await activate(docUri);
		const diagnostics = await waitForDiagnostics(docUri);
		assert.ok(diagnostics.length > 0, 'Expected diagnostics for file with errors');
		const errorRange = diagnostics[0].range;
		const actions = await vscode.commands.executeCommand<vscode.CodeAction[]>(
			'vscode.executeCodeActionProvider', docUri, errorRange
		);
		assert.ok(actions !== undefined, 'Code action provider should respond');
	}).timeout(timeout);
});
