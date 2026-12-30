import * as vscode from 'vscode';
import * as assert from 'assert';
import { getDocUri, activate, waitForDiagnostics } from './helper';

suite('Developer workflow test', () => {
	const timeout = 30000;

	test('Full edit cycle: open, see errors, fix, errors clear, rename', async () => {
		const docUri = getDocUri('workflow.mvel');
		await activate(docUri);

		const errorDiagnostics = await waitForDiagnostics(docUri);
		assert.ok(errorDiagnostics.length > 0, 'Expected diagnostics for file with type error');

		const doc = await vscode.workspace.openTextDocument(docUri);
		const editor = await vscode.window.showTextDocument(doc);
		const errorLine = errorDiagnostics[0].range.start.line;
		const lineText = doc.lineAt(errorLine).text;
		const errorStart = lineText.indexOf('"wrong type"');
		if (errorStart >= 0) {
			await editor.edit(editBuilder => {
				editBuilder.replace(
					new vscode.Range(errorLine, errorStart, errorLine, errorStart + '"wrong type"'.length),
					'0'
				);
			});
		}

		const clearedDiagnostics = await waitForDiagnostics(
			docUri,
			(d) => d.length === 0,
			15000
		);
		assert.strictEqual(clearedDiagnostics.length, 0, 'Expected diagnostics to clear after fix');

		const edit = await vscode.commands.executeCommand<vscode.WorkspaceEdit>(
			'vscode.executeDocumentRenameProvider', docUri, new vscode.Position(4, 12), 'total'
		);
		if (edit) {
			await vscode.workspace.applyEdit(edit);
		}

		const postRenameDiag = await waitForDiagnostics(docUri, (d) => d.length === 0, 15000);
		assert.strictEqual(postRenameDiag.length, 0, 'Expected no diagnostics after rename');

		await doc.save();
	}).timeout(timeout);
});
