#!/usr/bin/env python3
"""Keep the Android app translatable: no English in code, and every language complete in every string."""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

from languages import MAY_DROP_NUMBER, PLURAL_FORMS

ROOT = Path(__file__).resolve().parents[2]
MAIN = 'android/app/src/main'

# Files whose text only the model, the diary, the network or a log ever reads.
UNSEEN = {
    'analysis/GeminiNano.kt', 'analysis/NutritionTable.kt', 'analysis/OnDeviceCorrection.kt', 'analysis/OnDeviceInference.kt', 'analysis/ResponsesClient.kt',
    'coach/CoachContext.kt', 'coach/CoachEngine.kt', 'coach/CoachManualEdits.kt', 'coach/CoachPicks.kt', 'coach/CoachReads.kt',
    'coach/CoachTools.kt', 'coach/CoachWriteFingerprint.kt', 'connection/AuthSession.kt', 'connection/Credentials.kt',
    'connection/CredentialStore.kt', 'connection/IdTokenValidator.kt', 'connection/OAuthAttempt.kt', 'diary/CoachDeletedUndo.kt',
    'diary/CoachSegments.kt', 'diary/CoachTimeline.kt', 'diary/CoachWrites.kt', 'diary/DayReview.kt', 'diary/DiaryArchive.kt',
    'diary/DiaryDatabase.kt', 'diary/DiaryQueries.kt', 'diary/DiaryValidation.kt', 'diary/ManualNutritionStore.kt',
    'diary/FoodChecks.kt', 'diary/MealAnalysis.kt', 'diary/MealEdits.kt', 'diary/ProgressQueries.kt', 'diary/ProgressWrites.kt',
    'diary/SwiftJson.kt', 'diary/TrackingPlan.kt', 'onboarding/OnboardingTargets.kt', 'pip/PipRigAsset.kt',
}
# Put this on a line whose words nobody sees: `// not shown: a stored value`.
MARK = 'not shown'
VALUE = '\0'  # stands for ${…} in a scanned literal
NAMES = {'Mivu', 'ChatGPT', 'OpenAI', 'WhatsApp', 'Gemini Nano', 'Health Connect', 'Apple Intelligence'}  # the same in every language
# Internal errors and logs, and stored values that are only compared or mapped to a string.
INTERNAL = re.compile(r'InvalidData\(|Exception\(|\berror\(|\bcheck\(|\brequire\(|\bLog\.\w\(|testTag\(|@\S*Suppress|@Deprecated|label = "\w+"')
SHOWN = re.compile(r'(?:\b(?:Text|Label|setTitle|setText|setContentTitle|setContentText)\(|\b(?:contentDescription|stateDescription|onClickLabel) = )$')


def literals(source):
    """(line number, text, the code just before it) of every string literal, with templates as VALUE; nested literals are listed on their own."""
    found = []

    def string(i, line):
        quote = '"""' if source.startswith('"""', i) else '"'
        start, text, before, i = line, [], source[max(0, i - 40):i], i + len(quote)
        while i < len(source) and not source.startswith(quote, i):
            if source.startswith('${', i):
                i, line = code(i + 2, line, True)
                text.append(VALUE)
            elif source[i] == '$' and re.match(r'\w', source[i + 1:i + 2]):
                i += re.match(r'\$\w+', source[i:]).end()
                text.append(VALUE)
            elif source[i] == '\\' and quote == '"':
                text.append({'n': '\n', 't': '\t'}.get(source[i + 1], '' if source[i + 1] == 'u' else source[i + 1]))
                i += 6 if source[i + 1] == 'u' else 2
            else:
                line += source[i] == '\n'
                text.append(source[i])
                i += 1
        found.append((start, ''.join(text), before))
        return i + len(quote), line

    def code(i, line, nested):
        depth = 0
        while i < len(source):
            if source.startswith('//', i):
                i = source.find('\n', i) if '\n' in source[i:] else len(source)
            elif source.startswith('/*', i):
                end = source.index('*/', i) + 2
                line += source.count('\n', i, end)
                i = end
            elif source[i] == '"':
                i, line = string(i, line)
            elif source[i] == "'":
                i = source.index("'", i + (3 if source[i + 1] == '\\' else 1)) + 1
            else:
                if nested and source[i] == '}' and depth == 0:
                    return i + 1, line
                depth += (source[i] == '{') - (source[i] == '}')
                line += source[i] == '\n'
                i += 1
        return i, line

    code(0, 1, False)
    return found


WORDS = re.compile(r"[A-Za-z][A-Za-z’']+[,.]? [A-Za-z’']+")
TITLE = re.compile(r"^[A-Z][a-z’']+[.!?…]?$")
UNIT = re.compile(rf'{VALUE} ?(?:kcal|g|kg|lb|ml|min|days?|over|under|left)\b|^ (?:kcal|g|kg|lb)$')


def reads_as_text(literal):
    """Whether a person could be meant to read this: two words in a row, a capitalised word, or a value with its unit."""
    return bool(WORDS.search(literal) or TITLE.search(literal) or UNIT.search(literal))


def inline_errors(path, source):
    lines = source.split('\n')
    found = {}
    for line, text, before in literals(source):
        code = lines[line - 1]
        if MARK in code or INTERNAL.search(code) or text in NAMES or f'"{text}" ->' in code:
            continue
        if reads_as_text(text) or (SHOWN.search(before) and re.search('[A-Za-z]', text)):
            found[line] = text.replace(VALUE, '…')
    return [f'{path}:{line}: {text[:70]!r} belongs in strings.xml (or mark the line `// {MARK}: why`)' for line, text in sorted(found.items())]


PLACEHOLDER = re.compile(r'%(?:(\d+)\$)?([sd])')


def entries(path):
    """name → {form: text}: '' for a string, a quantity for plurals, an index for arrays."""
    found = {}
    for element in ET.parse(path).getroot():
        if element.get('translatable') == 'false':
            continue
        text = lambda e: ''.join(e.itertext())
        found[element.get('name')] = ({'': text(element)} if element.tag == 'string' else
                                      {item.get('quantity', str(i)): text(item) for i, item in enumerate(element)})
    return found


def placeholders(text):
    return sorted((number or str(i + 1)) + kind for i, (number, kind) in enumerate(PLACEHOLDER.findall(text.replace('%%', ''))))


def translation_errors(language, english, translated):
    found = [f'{language}: {name} is not translated' for name in english if name not in translated]
    for name, forms in translated.items():
        if name not in english:
            found.append(f'{language}: {name} is not in values/strings.xml')
            continue
        source = english[name]
        plural = 'other' in source
        want = PLURAL_FORMS[language] if plural else set(source)
        if set(forms) != want:
            found.append(f'{language}: {name} has the forms {sorted(forms)}, it needs {sorted(want)}')
        for form, text in forms.items():
            expected, got = placeholders(source.get(form, source.get('other', ''))), placeholders(text)
            if got != expected and not (plural and form in MAY_DROP_NUMBER and set(got) <= set(expected)):
                found.append(f'{language}: {name} {form} has the placeholders {got}, English has {expected}')
            if not text.strip():
                found.append(f'{language}: {name} {form} is empty')
    return found


def main():
    java = ROOT / MAIN / 'java/com/yakov103/mivu'
    errors = []
    for path in sorted(java.rglob('*.kt')):
        if str(path.relative_to(java)) not in UNSEEN:
            errors += inline_errors(path.relative_to(ROOT), path.read_text())
    errors += [f'UNSEEN names a file that is gone: {name}' for name in sorted(UNSEEN) if not (java / name).is_file()]
    resources = ROOT / MAIN / 'res'
    english = entries(resources / 'values/strings.xml')
    for path in sorted(resources.glob('values-*/strings.xml')):
        language = {'iw': 'he'}.get(code := path.parent.name.removeprefix('values-'), code)
        errors += translation_errors(language, english, entries(path))
    print('\n'.join(errors) if errors else 'Android strings are complete.')
    return 1 if errors else 0


if __name__ == '__main__':
    sys.exit(main())
