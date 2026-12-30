import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForResult } from './helper';

suite('Folding range tests', () => {
	const timeout = 20000;

	test('Folding ranges covers class body and method body', async () => {
		const docUri = getDocUri('types.mvel');
		await activate(docUri);
		const ranges = await waitForResult<vscode.FoldingRange[]>(
			'vscode.executeFoldingRangeProvider', [docUri]
		);
		assert.ok(ranges.length >= 2, `Expected at least 2 folding ranges (class + methods), got ${ranges.length}`);
	}).timeout(timeout);
});
