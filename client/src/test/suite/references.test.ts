import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('References tests', () => {
	const timeout = 20000;

	test('Find references returns all usages of a variable', async () => {
		const docUri = getDocUri('rename-target.mvel');
		await activate(docUri);
		const locations = await waitForResult<vscode.Location[]>(
			'vscode.executeReferenceProvider', [docUri, new vscode.Position(4, 12)]
		);
		assert.ok(locations.length >= 4, `Expected at least 4 references for 'total', got ${locations.length}`);
	}).timeout(timeout);
});
