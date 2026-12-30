/* --------------------------------------------------------------------------------------------
 * Copyright (c) Microsoft Corporation. All rights reserved.
 * Licensed under the MIT License. See License.txt in the project root for license information.
 * ------------------------------------------------------------------------------------------ */

import * as fs from 'fs';
import * as path from 'path';
import * as vscode from 'vscode';

// Import the language client, language client options and server options from VSCode language client.
import {LanguageClient, LanguageClientOptions, ServerOptions, StreamInfo} from 'vscode-languageclient/node';
import * as net from "net";
import {javaExecutable, problemWith} from './java';

export async function activate(context: vscode.ExtensionContext): Promise<{ ready: Promise<void> }> {
    console.log('on activate, your extension "mvel"....');
    let serverOptions: ServerOptions  | undefined = undefined;

    const DEBUG_MODE = process.env.LSDEBUG;

    console.log('DEBUG_MODE ' + DEBUG_MODE);

    if (DEBUG_MODE === 'true') {
        console.log('Starting in debug mode');
        let connectionInfo = {
            port: 9925,
            host: "127.0.0.1"
        };
        console.log('connectionInfo ' + connectionInfo);
        serverOptions = () => {
            // Connect to language server via socket
            let socket = net.connect(connectionInfo);
            let result: StreamInfo = {
                writer: socket,
                reader: socket
            };
            return Promise.resolve(result);

        };
    } else {
        console.log('Starting without debug');

        // path to the launcher.jar
        let serverJar = path.join(__dirname, "..", 'lib', 'mvel3-lsp-server-jar-with-dependencies.jar');
        if (fs.existsSync(serverJar)) {
            console.log(`${serverJar} exists`);
        } else {
            console.error(`${serverJar} does not exist : The extension won't work`);
            vscode.window.showErrorMessage(`MVEL: the language server is missing (${serverJar}). Installing the extension again should help.`);
            return { ready: Promise.resolve() };
        }

        const executable = javaExecutable(javaHomes());
        console.log('java: ' + executable);
        const problem = await problemWith(executable);
        if (problem) {
            console.error(problem);
            // not awaited: the message stays until the user closes it
            vscode.window.showErrorMessage(`${problem} Set 'mvel3.java.home' and reload the window.`, 'Open Settings').then((answer) => {
                if (answer) {
                    vscode.commands.executeCommand('workbench.action.openSettings', 'mvel3.java.home');
                }
            });
            return { ready: Promise.resolve() };
        }
        const args: string[] = ['-jar', serverJar];

        serverOptions = {
            command: executable,
            args: [...args],
            options: {}
        };
    }

    if (serverOptions) {
        console.log('serverOptions ' + serverOptions);
        // Options to control the language client
        let clientOptions: LanguageClientOptions = {
            // Register the server for mvel3 documents
            documentSelector: [{scheme: 'file', language: 'mvel3'}],
            // The settings at the start; later changes are sent because of configurationSection
            initializationOptions: {mvel3: vscode.workspace.getConfiguration('mvel3')},
            synchronize: {
                configurationSection: 'mvel3',
                // where the types come from that a document can use
                fileEvents: [
                    vscode.workspace.createFileSystemWatcher('**/{pom.xml,*.gradle,*.gradle.kts}'),
                    vscode.workspace.createFileSystemWatcher('**/*.{java,class,jar,mvel}')
                ]
            }
        };
        // Create the language client and start the client.
        let languageClient: LanguageClient = new LanguageClient('Mvel3', 'MVel3 Language Server', serverOptions, clientOptions);
        
        const ready = languageClient.start();
        context.subscriptions.push(languageClient);

        console.log('Congratulations, your extension "mvel" is now active!');
        return { ready };
    }
    return { ready: Promise.resolve() };
}

// this method is called when your extension is deactivated
export function deactivate() { 
	console.log('Your extension "mvel" is now deactivated!');
}

/** Where Java can be, the first that is set counts. */
function javaHomes(): (string | undefined)[] {
    return [
        vscode.workspace.getConfiguration('mvel3').get<string>('java.home'),
        vscode.workspace.getConfiguration().get<string>('java.home'),
        // GHA_JAVA_HOME is to specify JAVA_HOME for Github Action (MacOS changes JAVA_HOME internally)
        process.env.GHA_JAVA_HOME,
        process.env.JAVA_HOME
    ];
}
