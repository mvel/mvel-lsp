import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Signature help tests', () => {
	const timeout = 20000;

	test('Signature help at a method call shows parameter hints', async () => {
		const docUri = getDocUri('signature.mvel');
		await activate(docUri);
		const help = await waitForResult<vscode.SignatureHelp>(
			'vscode.executeSignatureHelpProvider', [docUri, new vscode.Position(8, 18)],
			(h: vscode.SignatureHelp) => h != null && h.signatures.length > 0
		);
		assert.ok(help.signatures.length > 0, 'Expected at least one signature');
		assert.ok(help.signatures[0].parameters.length > 0, 'Expected parameters in signature');
	}).timeout(timeout);
});
