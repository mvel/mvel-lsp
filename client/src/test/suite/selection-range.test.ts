import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Selection range tests', () => {
	const timeout = 20000;

	test('Selection range expands from identifier through expression', async () => {
		const docUri = getDocUri('rename-target.mvel');
		await activate(docUri);
		const ranges = await waitForResult<vscode.SelectionRange[]>(
			'vscode.executeSelectionRangeProvider', [docUri, [new vscode.Position(5, 8)]]
		);
		assert.ok(ranges.length > 0, 'Expected selection ranges');
		let depth = 0;
		let current: vscode.SelectionRange | undefined = ranges[0];
		while (current) {
			depth++;
			current = current.parent;
		}
		assert.ok(depth >= 2, `Expected selection range depth >= 2, got ${depth}`);
	}).timeout(timeout);
});
