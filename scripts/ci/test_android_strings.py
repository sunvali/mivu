import unittest

from android_strings import inline_errors, literals, translation_errors


class AndroidStringsTest(unittest.TestCase):
    def flagged(self, line):
        return bool(inline_errors('Screen.kt', line))

    def test_english_in_code_is_caught(self):
        for line in ('Text("Save")', 'val a = "Could not save"', 'val a = "$n kcal"', 'val a = "${format(n)} over"', 'Text("kcal")',
                     'contentDescription = "close"', 'title = "Undo"', 'val a = """Two words"""'):
            self.assertTrue(self.flagged(line), line)

    def test_code_values_are_left_alone(self):
        for line in ('Text(stringResource(R.string.save))', 'if (unit == "kg") 1', 'Modifier.testTag("Meal row")', 'Text("$a · $b")',
                     '// "Not code at all"', '/* "Nor this" */', 'throw DiaryError.InvalidData("coach turn")', '"Direct item edit" -> R.string.x',
                     'val a = "Celiac" // not shown: stored', 'Text("ChatGPT")', "val quote = '\"'; val key = \"id\""):
            self.assertFalse(self.flagged(line), line)

    def test_a_literal_inside_a_template_is_read_on_its_own_line(self):
        self.assertEqual([(2, 'Two words'), (2, '\0!')], [(line, text) for line, text, _ in literals('\n"${f("Two words")}!"')])

    def test_a_language_must_be_complete(self):
        english = {'days': {'one': '%1$d day', 'other': '%1$d days'}, 'left': {'': '%1$s of %2$s'}, 'ok': {'': 'OK'}}
        good = {'days': {'one': 'יום אחד', 'two': 'יומיים', 'other': '%1$d ימים'}, 'left': {'': '%2$s מתוך %1$s'}, 'ok': {'': 'אישור'}}
        self.assertEqual([], translation_errors('he', english, good))
        for name, forms in (('ok', None), ('days', {'one': 'יום', 'other': '%1$d ימים'}), ('left', {'': '%1$s'}),
                            ('days', {'one': 'יום', 'two': 'יומיים', 'other': 'ימים'}), ('old', {'': 'ישן'}), ('ok', {'': ' '})):
            broken = {**good, name: forms}
            if forms is None:
                del broken[name]
            self.assertEqual(1, len(translation_errors('he', english, broken)), name)


if __name__ == '__main__':
    unittest.main()
