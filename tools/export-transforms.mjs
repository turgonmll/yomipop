// Export Yomitan's Japanese deinflection rules to JSON for japreader.core.deinflect.Deinflector.
//
// Usage: node tools/export-transforms.mjs <yomitan checkout> <output.json>
//   e.g. git clone --depth 1 https://github.com/yomidevs/yomitan /tmp/yomitan
//        node tools/export-transforms.mjs /tmp/yomitan core/src/main/assets/ja-transforms.json
//
// The rules are Yomitan's work (GPL-3.0, https://github.com/yomidevs/yomitan);
// this script only changes their format. Rules are kept as literal strings: the
// script fails if any rule needs real regular-expression matching.
import {execFileSync} from 'node:child_process';
import {writeFileSync} from 'node:fs';
import path from 'node:path';
import {pathToFileURL} from 'node:url';

const [yomitanDir, outFile] = process.argv.slice(2);
if (!yomitanDir || !outFile) {
    console.error('Usage: node tools/export-transforms.mjs <yomitan checkout> <output.json>');
    process.exit(1);
}

const file = path.resolve(yomitanDir, 'ext/js/language/ja/japanese-transforms.js');
const {japaneseTransforms} = await import(pathToFileURL(file).href);

let commit = 'unknown';
try {
    commit = execFileSync('git', ['-C', yomitanDir, 'rev-parse', 'HEAD'], {encoding: 'utf8'}).trim();
} catch { /* not a git checkout */ }

const META = /[\\^$.*+?()[\]{}|]/;

/** The literal text a rule's regular expression matches, or an error if it is not literal. */
function literal(rule, where) {
    let src = rule.isInflected.source;
    if (rule.type === 'suffix') src = src.replace(/\$$/, '');
    else if (rule.type === 'prefix') src = src.replace(/^\^/, '');
    else if (rule.type === 'wholeWord') src = src.replace(/^\^/, '').replace(/\$$/, '');
    else throw new Error(`${where}: unknown rule type ${rule.type}`);
    if (META.test(src)) throw new Error(`${where}: rule is a real regular expression: ${rule.isInflected.source}`);
    return src;
}

/** The replacement text: read from the rule itself by applying it to a sample. */
function replacement(rule, inflected) {
    if (rule.type === 'suffix') return rule.deinflected;
    if (rule.type === 'wholeWord') return rule.deinflect(inflected);
    // prefix: deinflect(inflected + X) = replacement + X
    return rule.deinflect(inflected + '\u0000').slice(0, -1);
}

const transforms = Object.entries(japaneseTransforms.transforms).map(([id, t]) => ({
    id,
    name: t.name,
    description: t.description ?? null,
    rules: t.rules.map((rule, i) => {
        const where = `${id}.rules[${i}]`;
        const inflected = literal(rule, where);
        const deinflected = replacement(rule, inflected);
        // Check the conversion: applying our literal rule must equal applying Yomitan's.
        const sample = rule.type === 'suffix' ? '\u0000' + inflected : rule.type === 'prefix' ? inflected + '\u0000' : inflected;
        const ours = rule.type === 'suffix' ? sample.slice(0, -inflected.length) + deinflected
            : rule.type === 'prefix' ? deinflected + sample.slice(inflected.length) : deinflected;
        if (ours !== rule.deinflect(sample)) throw new Error(`${where}: conversion mismatch`);
        return {type: rule.type, inflected, deinflected, conditionsIn: rule.conditionsIn, conditionsOut: rule.conditionsOut};
    }),
}));

const conditions = Object.fromEntries(Object.entries(japaneseTransforms.conditions).map(([name, c]) => [name, {
    name: c.name,
    isDictionaryForm: c.isDictionaryForm,
    ...(c.subConditions ? {subConditions: c.subConditions} : {}),
}]));

const out = {
    source: `Yomitan ext/js/language/ja/japanese-transforms.js @ ${commit} (GPL-3.0, https://github.com/yomidevs/yomitan)`,
    conditions,
    transforms,
};
writeFileSync(outFile, JSON.stringify(out, null, 1) + '\n');
const ruleCount = transforms.reduce((n, t) => n + t.rules.length, 0);
console.log(`Wrote ${outFile}: ${Object.keys(conditions).length} conditions, ${transforms.length} transforms, ${ruleCount} rules`);
