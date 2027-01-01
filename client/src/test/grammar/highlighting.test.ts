import * as assert from 'assert';
import * as fs from 'fs';
import * as path from 'path';
import { extensionRoot, manifest, scopesOf, tokenize } from './tokenizer';

/**
 * Syntax highlighting of MVEL 3: what each piece of a line is taken for by the grammar that the
 * extension contributes. The grammar runs here as it does in VS Code, without starting VS Code.
 */

async function assertScope(text: string, piece: string, scope: string, occurrence = 0) {
	const scopes = await scopesOf(text, piece, occurrence);
	assert.ok(scopes.some((actual) => actual === scope || actual.startsWith(scope + '.')),
		`'${piece}' in '${text}' should be ${scope} but is [${scopes.join(', ')}]`);
}

async function assertNoScope(text: string, piece: string, scope: string, occurrence = 0) {
	const scopes = await scopesOf(text, piece, occurrence);
	assert.ok(!scopes.some((actual) => actual === scope || actual.startsWith(scope + '.')),
		`'${piece}' in '${text}' should not be ${scope} but is [${scopes.join(', ')}]`);
}

suite('Extension manifest', () => {
	test('The files that the manifest names exist', () => {
		const contributes = manifest().contributes;
		for (const file of [contributes.languages[0].configuration, contributes.grammars[0].path]) {
			assert.ok(fs.existsSync(path.join(extensionRoot, file)), file + ' does not exist');
		}
	});

	test('Brackets of the language are configured', () => {
		const configuration = JSON.parse(fs.readFileSync(
			path.join(extensionRoot, manifest().contributes.languages[0].configuration), 'utf8'));
		assert.deepStrictEqual(configuration.brackets, [['{', '}'], ['[', ']'], ['(', ')']]);
		assert.strictEqual(configuration.comments.lineComment, '//');
	});
});

suite('Highlighting: what Java has too', () => {
	test('Statements', async () => {
		for (const word of ['if', 'else', 'for', 'while', 'do', 'switch', 'case', 'return', 'try', 'catch', 'finally', 'throw', 'break', 'continue', 'yield']) {
			await assertScope(`${word} (done) { }`, word, 'keyword.control');
		}
	});

	test('Declarations and modifiers', async () => {
		const unit = 'public final class Clinic extends Ward implements Open { }';
		await assertScope(unit, 'public', 'storage.modifier');
		await assertScope(unit, 'final', 'storage.modifier');
		await assertScope(unit, 'class', 'keyword.other');
		await assertScope(unit, 'extends', 'keyword.other');
		await assertScope(unit, 'implements', 'keyword.other');
		await assertScope(unit, 'Clinic', 'entity.name.type');
		await assertScope('import java.util.List;', 'import', 'keyword.other');
		await assertScope('package org.example;', 'package', 'keyword.other');
		await assertScope('public sealed interface Shape permits Circle { }', 'sealed', 'storage.modifier');
		await assertScope('public non-sealed class Circle { }', 'non-sealed', 'storage.modifier');
	});

	test('Types of the language', async () => {
		for (const type of ['boolean', 'byte', 'char', 'short', 'int', 'long', 'float', 'double', 'void', 'var']) {
			await assertScope(`${type} count;`, type, 'storage.type');
		}
	});

	test('Values of the language', async () => {
		await assertScope('var done = true;', 'true', 'constant.language');
		await assertScope('var done = false;', 'false', 'constant.language');
		await assertScope('var next = null;', 'null', 'constant.language');
		await assertScope('return this.name;', 'this', 'variable.language');
		await assertScope('super.close();', 'super', 'variable.language');
	});

	test('Comments', async () => {
		await assertScope('var a = 1; // the first', '// the first', 'comment.line.double-slash');
		await assertScope('var a = /* the first */ 1;', ' the first ', 'comment.block');
		const lines = await tokenize('/*\n if (a) return;\n*/\nreturn;');
		const inside = lines.filter((piece) => piece.text.includes('if (a) return;'))[0];
		assert.ok(inside.scopes.some((scope) => scope.startsWith('comment.block')), 'a comment goes on over lines');
		await assertScope('/*\n a\n*/\nreturn;', 'return', 'keyword.control');
		await assertScope('/** The clinic. */', ' The clinic. ', 'comment.block.documentation');
	});

	test('Strings and characters', async () => {
		await assertScope('var name = "Ann";', 'Ann', 'string.quoted.double');
		await assertScope('var name = "say \\"hi\\" if";', '\\"', 'constant.character.escape');
		await assertNoScope('var name = "if (a) return";', 'if (a) return', 'keyword.control');
		await assertScope("var initial = 'A';", 'A', 'string.quoted.single');
		const block = await tokenize('var text = """\n    if "quoted" return\n    """;\nreturn;');
		const inside = block.filter((piece) => piece.text.includes('if "quoted" return'))[0];
		assert.ok(inside.scopes.some((scope) => scope.startsWith('string.quoted.triple')), 'a text block goes on over lines');
		await assertScope('var text = """\n    a\n    """;\nreturn;', 'return', 'keyword.control');
	});

	test('Numbers', async () => {
		for (const number of ['0', '42', '1_000', '42L', '0x1F', '0b1010', '017', '3.14', '3.14f', '1e10', '2.5e-3d', '.5']) {
			await assertScope(`var n = ${number};`, number, 'constant.numeric');
		}
	});

	test('Annotations and calls', async () => {
		await assertScope('@Override public String toString() { }', '@Override', 'storage.type.annotation');
		await assertScope('patient.setName("Ann");', 'setName', 'entity.name.function');
		await assertNoScope('if (done) { }', 'if', 'entity.name.function');
		await assertScope('var next = new Person("Ann", 41);', 'new', 'keyword.control.new');
		await assertScope('var next = new Person("Ann", 41);', 'Person', 'entity.name.type');
	});

	test('Operators', async () => {
		for (const operator of ['==', '!=', '<=', '>=', '&&', '||', '+', '-', '*', '/', '%', '=', '+=', '->', '::', '<', '>']) {
			await assertScope(`a ${operator} b`, operator, 'keyword.operator');
		}
		await assertScope('if (visitor instanceof Person other) { }', 'instanceof', 'keyword.operator.word');
	});
});

suite('Highlighting: what MVEL 3 adds', () => {
	test('modify and with blocks', async () => {
		await assertScope('modify (patient) { age = 42; }', 'modify', 'keyword.control');
		await assertScope('with (patient) { age = 42; }', 'with', 'keyword.control');
	});

	test('Null-safe navigation, non-null assertion and elvis', async () => {
		await assertScope('var city = patient?.address?.city;', '?.', 'keyword.operator.null-safe');
		await assertScope('var city = patient!.address;', '!.', 'keyword.operator.non-null');
		await assertScope('var city = patient.city ?: "unknown";', '?:', 'keyword.operator.elvis');
		// a conditional keeps its two operators
		await assertNoScope('var a = done ? 1 : 2;', '?', 'keyword.operator.elvis');
	});

	test('Power and uncertainty', async () => {
		await assertScope('var area = side ** 2;', '**', 'keyword.operator.power');
		await assertScope('var reading = 120 ± 5;', '±', 'keyword.operator.uncertainty');
	});

	test('Ranges, slices and positions from the end', async () => {
		await assertScope('var doses = 1..10;', '..', 'keyword.operator.range');
		await assertScope('var doses = 1..10;', '1', 'constant.numeric');
		await assertScope('var doses = 1..10;', '10', 'constant.numeric');
		await assertScope('var doses = 1..<10;', '..<', 'keyword.operator.range');
		await assertScope('var doses = 0..100 step 5;', 'step', 'keyword.operator.word');
		await assertScope('var tail = names[2..$];', '$', 'constant.language.end-position');
		await assertScope('var last = names[^1];', '^', 'keyword.operator');
		// a name with a dollar stays a name
		await assertNoScope('var $total = 1;', '$total', 'constant.language');
	});

	test('Named operators between two values', async () => {
		for (const operator of ['in', 'contains', 'matches', 'soundslike', 'strsim']) {
			await assertScope(`if (name ${operator} other) { }`, operator, 'keyword.operator.word');
		}
		await assertScope('if (city in ["Tokyo", "Osaka"]) { }', 'in', 'keyword.operator.word');
		await assertScope('if (name matches "A.*") { }', 'matches', 'keyword.operator.word');
	});

	test('Words that are operators are still names of methods and variables', async () => {
		await assertNoScope('names.contains("Ann");', 'contains', 'keyword.operator');
		await assertScope('names.contains("Ann");', 'contains', 'entity.name.function');
		await assertNoScope('name.matches("A.*");', 'matches', 'keyword.operator');
		await assertNoScope('int step = 5;', 'step', 'keyword.operator');
		await assertNoScope('var in = stream;', 'in', 'keyword.operator');
		await assertNoScope('foreach(names);', 'foreach', 'keyword.control');
	});

	test('Inline casts and hash tags', async () => {
		const cast = 'waiting#ArrayList#.trimToSize();';
		await assertScope(cast, '#', 'keyword.operator.cast', 0);
		await assertScope(cast, 'ArrayList', 'entity.name.type');
		await assertScope(cast, '#', 'keyword.operator.cast', 1);
		await assertScope('var total = pi#double# * hour;', 'double', 'storage.type');
		await assertScope('due#java.util.Date#.time', 'Date', 'entity.name.type');
		await assertScope('var price = 100#EUR;', 'EUR', 'entity.name.tag');
		await assertScope('var price = 100#EUR;', '100', 'constant.numeric');
	});

	test('BigDecimal and BigInteger literals', async () => {
		await assertScope('var price = 19.99B;', '19.99B', 'constant.numeric.big-decimal');
		await assertScope('var price = 20B;', '20B', 'constant.numeric.big-decimal');
		await assertScope('var count = 12I;', '12I', 'constant.numeric.big-integer');
		await assertScope('var count = 1_000I;', '1_000I', 'constant.numeric.big-integer');
		// a binary number is not a BigDecimal
		await assertNoScope('var mask = 0b11;', '0b11', 'constant.numeric.big-decimal');
	});

	test('Numbers with a unit', async () => {
		await assertScope('var distance = 10km;', '10', 'constant.numeric');
		await assertScope('var distance = 10km;', 'km', 'keyword.other.unit');
		await assertScope('var weight = 2.5kg;', 'kg', 'keyword.other.unit');
		await assertScope('var weight = 2.5kg;', '2.5', 'constant.numeric');
		await assertScope('var reading = 120 ± 0.5mmHg;', '0.5', 'constant.numeric');
		// the suffixes of Java and of the big numbers are no units
		await assertNoScope('var count = 42L;', '42L', 'keyword.other.unit');
	});

	test('OOPath', async () => {
		await assertScope('var names = hospital./wards/patients/name;', './', 'keyword.operator.oopath');
		await assertScope('var names = hospital./wards/patients[age > 3]/name;', 'age', 'variable');
		// a comment after a dot is a comment, as the lexer has it
		await assertScope('var name = patient./* the */name;', ' the ', 'comment.block');
		await assertScope('var name = patient.// the name', '// the name', 'comment.line.double-slash');
		// a wildcard step is not the start of a comment
		await assertScope('var all = hospital./*/name;', './', 'keyword.operator.oopath');
		await assertNoScope('var all = hospital./*/name;', 'name', 'comment');
	});

	test('match expression keywords and built-in functions', async () => {
		await assertScope('match(event) { status: "active" }', 'match', 'keyword.control');
		await assertScope('match (event) { level: 5 }', 'match', 'keyword.control');
		await assertScope('match(event) { temp: 100 where temp > 50 }', 'where', 'keyword.control');
		await assertScope('match(event) { name: { prefix("high") } }', 'prefix', 'support.function');
		await assertScope('match(event) { code: { matches("[A-Z]+") } }', 'matches', 'support.function');
		// binary operator form of matches is still a named operator
		await assertScope('if (name matches "A.*") { }', 'matches', 'keyword.operator.word');
		// match without ( is a name, not a keyword
		await assertNoScope('var match = true;', 'match', 'keyword.control');
		// where without a following expression is a name, not a keyword
		await assertNoScope('var where = "here";', 'where', 'keyword.control');
		// prefix without ( is a name, not a built-in function
		await assertNoScope('var prefix = "pre";', 'prefix', 'support.function');
	});

	test('List, map and tuple literals keep what is in them', async () => {
		await assertScope('var ages = ["ann": 41, "bob": 7];', 'ann', 'string.quoted.double');
		await assertScope('var ages = ["ann": 41, "bob": 7];', '41', 'constant.numeric');
		await assertScope('var pair = ("ann", 41);', '41', 'constant.numeric');
		await assertScope('var (name, age) = pair;', 'var', 'storage.type');
		await assertScope('patient{ age = 42, name = "Ann" };', '42', 'constant.numeric');
	});
});
