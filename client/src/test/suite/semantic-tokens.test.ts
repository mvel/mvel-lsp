import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Semantic tokens tests', () => {
	const timeout = 20000;

	test('Semantic tokens returns non-empty token data', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const tokens = await waitForResult<vscode.SemanticTokens>(
			'vscode.provideDocumentSemanticTokens', [docUri],
			(t: vscode.SemanticTokens) => t != null && t.data.length > 0
		);
		assert.ok(tokens.data.length > 0, 'Expected semantic token data');
		assert.strictEqual(tokens.data.length % 5, 0, 'Token data should be groups of 5 integers');
	}).timeout(timeout);

	test('Semantic tokens legend has expected token types', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const legend = await vscode.commands.executeCommand<vscode.SemanticTokensLegend>(
			'vscode.provideDocumentSemanticTokensLegend', docUri
		);
		assert.ok(legend, 'Expected semantic tokens legend');
		assert.ok(legend.tokenTypes.includes('keyword'), 'Legend should include keyword type');
		assert.ok(legend.tokenTypes.includes('type'), 'Legend should include type');
		assert.ok(legend.tokenTypes.includes('operator'), 'Legend should include operator');
	}).timeout(timeout);
});
