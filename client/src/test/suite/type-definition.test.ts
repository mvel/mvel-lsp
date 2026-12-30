import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Type definition tests', () => {
	const timeout = 20000;

	test('Type-definition on a typed variable jumps to the type', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const locations = await waitForResult<vscode.Location[]>(
			'vscode.executeTypeDefinitionProvider', [docUri, new vscode.Position(13, 12)]
		);
		assert.ok(locations.length > 0, 'Expected type definition for type reference');
	}).timeout(timeout);
});
