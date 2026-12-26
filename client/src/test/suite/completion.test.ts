/* --------------------------------------------------------------------------------------------
 * Copyright (c) Microsoft Corporation. All rights reserved.
 * Licensed under the MIT License. See License.txt in the project root for license information.
 * ------------------------------------------------------------------------------------------ */

import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate } from './helper';

suite('Completion tests', () => {
	// increase timeout from the default 2000ms because helper.activate waits 2000ms for server startup
	const timeout = 20000;

	test('Completes "trimToSize" after an inline cast to ArrayList, in incomplete code', async () => {
		await testCompletion(getDocUri('incomplete.mvel'), new vscode.Position(7, 21), {
			items: [
				{ label: 'trimToSize', kind: vscode.CompletionItemKind.Method }
			]
		});
	}).timeout(timeout);

	test('Completes members after null-safe navigation "?."', async () => {
		await testCompletion(getDocUri('nullSafe.mvel'), new vscode.Position(7, 13), {
			items: [
				{ label: 'append', kind: vscode.CompletionItemKind.Method },
				{ label: 'reverse', kind: vscode.CompletionItemKind.Method }
			]
		});
	}).timeout(timeout);

	test('Completes members of a list literal in a script', async () => {
		await testCompletion(getDocUri('script.mvel'), new vscode.Position(1, 18), {
			items: [
				{ label: 'size', kind: vscode.CompletionItemKind.Method },
				{ label: 'add', kind: vscode.CompletionItemKind.Method }
			]
		});
	}).timeout(timeout);

	test('Completes the statements of MVEL in a script', async () => {
		await testCompletion(getDocUri('script.mvel'), new vscode.Position(2, 0), {
			items: [
				{ label: 'modify', kind: vscode.CompletionItemKind.Keyword },
				{ label: 'with', kind: vscode.CompletionItemKind.Keyword },
				{ label: 'var', kind: vscode.CompletionItemKind.Keyword }
			]
		});
	}).timeout(timeout);
});

async function testCompletion(
	docUri: vscode.Uri,
	position: vscode.Position,
	expectedCompletionList: vscode.CompletionList
) {
	await activate(docUri);

	// Wait a bit more to ensure server is fully ready
	await new Promise(resolve => setTimeout(resolve, 1000));

	// Executing the command `vscode.executeCompletionItemProvider` to simulate triggering completion
	const actualCompletionList = (await vscode.commands.executeCommand(
		'vscode.executeCompletionItemProvider',
		docUri,
		position
	)) as vscode.CompletionList;

	console.log('actualCompletionList items count: ' + actualCompletionList.items.length);
	if (actualCompletionList.items.length > 0) {
		console.log('First few items: ' + actualCompletionList.items.slice(0, 5).map(item => item.label).join(', '));
	}

	assert.ok(actualCompletionList.items.length >= expectedCompletionList.items.length);

	expectedCompletionList.items.forEach((expectedItem) => {
		const actualItem = actualCompletionList.items.find(item => item.label === expectedItem.label);
		assert(actualItem);
		assert.strictEqual(actualItem.kind, expectedItem.kind);
	});
}
