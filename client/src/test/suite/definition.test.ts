import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Definition tests', () => {
	const timeout = 20000;

	test('Go-to-definition on a variable usage jumps to declaration', async () => {
		const docUri = getDocUri('rename-target.mvel');
		await activate(docUri);
		const locations = await waitForResult<vscode.Location[]>(
			'vscode.executeDefinitionProvider', [docUri, new vscode.Position(5, 8)]
		);
		assert.ok(locations.length > 0, 'Expected at least one definition');
		assert.strictEqual(locations[0].range.start.line, 4);
	}).timeout(timeout);

	test('Go-to-definition on a method call jumps to the method', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const locations = await waitForResult<vscode.Location[]>(
			'vscode.executeDefinitionProvider', [docUri, new vscode.Position(36, 18)]
		);
		assert.ok(locations.length > 0, 'Expected definition for method call');
	}).timeout(timeout);
});
