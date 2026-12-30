import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForDiagnostics } from './helper';

suite('Diagnostics tests', () => {
	const timeout = 20000;

	test('Opening a file with type errors produces diagnostics', async () => {
		const docUri = getDocUri('errors.mvel');
		await activate(docUri);
		const diagnostics = await waitForDiagnostics(docUri);
		assert.ok(diagnostics.length > 0, 'Expected diagnostics for file with type errors');
		assert.ok(diagnostics.some(d => d.severity === vscode.DiagnosticSeverity.Error),
			'Expected at least one error-level diagnostic');
	}).timeout(timeout);
});
