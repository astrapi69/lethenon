#!/usr/bin/env python3
"""Tests for pit_floor.py against throwaway parts files, source trees and PIT reports (#327).

Every report is written here in the form PIT writes its mutations.xml, so no PIT run is involved.

Run: python3 scripts/pit_floor_test.py
"""

import json
import shutil
import subprocess
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

SCRIPT = Path(__file__).resolve().parent / "pit_floor.py"
MUTATORS = ["MATH", "NEGATE_CONDITIONALS", "VOID_METHOD_CALLS"]
DETECTED = ("KILLED", "TIMED_OUT", "MEMORY_ERROR", "RUN_ERROR", "NON_VIABLE")


def run(*arguments):
    return subprocess.run([sys.executable, "-I", str(SCRIPT), *map(str, arguments)],
                          capture_output=True, text=True)


def mutation(mutated_class, status, line=1, method="method",
             mutator="org.pitest.mutationtest.engine.gregor.mutators.MathMutator",
             description="replaced one thing with another"):
    detected = "true" if status in DETECTED else "false"
    return (f"<mutation detected='{detected}' status='{status}' numberOfTestsRun='1'>"
            f"<sourceFile>Source.java</sourceFile><mutatedClass>{mutated_class}</mutatedClass>"
            f"<mutatedMethod>{method}</mutatedMethod><methodDescription>()V</methodDescription>"
            f"<lineNumber>{line}</lineNumber>"
            f"<mutator>{mutator}</mutator>"
            "<indexes><index>1</index></indexes><blocks><block>1</block></blocks><killingTest/>"
            f"<description>{description}</description></mutation>")


class Workspace(unittest.TestCase):

    def setUp(self):
        self.root = Path(tempfile.mkdtemp(prefix="pit-floor-test."))
        self.addCleanup(shutil.rmtree, self.root, True)
        self.parts_file = self.root / "mutation-parts.json"
        self.sources = self.root / "src"
        self.reports = self.root / "reports"

    def write_parts(self, parts, floor=85, mutators=None):
        self.parts_file.write_text(json.dumps(
            {"floor": floor, "mutators": MUTATORS if mutators is None else mutators, "parts": parts}))

    def write_class(self, name):
        path = self.sources / (name.replace(".", "/") + ".java")
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text("class Source {}\n")

    def write_report(self, part, statuses, mutated_class="p.Alpha", folder=""):
        directory = self.reports / ("pit-" + part) / folder
        directory.mkdir(parents=True, exist_ok=True)
        (directory / "mutations.xml").write_text(
            "<?xml version='1.0' encoding='UTF-8'?>\n<mutations partial='true'>\n"
            + "\n".join(mutation(mutated_class, status) for status in statuses) + "\n</mutations>\n")

    def write_mutations(self, part, mutations):
        directory = self.reports / ("pit-" + part)
        directory.mkdir(parents=True, exist_ok=True)
        (directory / "mutations.xml").write_text(
            "<?xml version='1.0' encoding='UTF-8'?>\n<mutations partial='true'>\n"
            + "\n".join(mutations) + "\n</mutations>\n")

    def two_parts(self, floor=85):
        self.write_parts([{"name": "alpha", "targets": ["p.A*"]}, {"name": "beta", "targets": ["p.B*"]}],
                         floor=floor)


class FloorTest(Workspace):

    def test_the_sum_of_the_parts_is_held_to_the_floor_at_its_edges(self):
        cases = [("one mutation above the floor", 18, 0), ("exactly the floor", 17, 0),
                 ("one mutation below the floor", 16, 1)]
        for name, detected, expected in cases:
            with self.subTest(name):
                self.two_parts(floor=85)
                self.write_report("alpha", ["KILLED"] * 10)
                self.write_report("beta", ["KILLED"] * (detected - 10) + ["SURVIVED"] * (20 - detected),
                                  mutated_class="p.Beta")
                result = run("floor", self.parts_file, self.reports)
                self.assertEqual(expected, result.returncode, result.stdout + result.stderr)
                self.assertIn(f"{detected} of 20 detected", result.stdout)
                self.assertIn("floor 85 %", result.stdout)

    def test_a_met_floor_prints_every_part_and_what_it_counted(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 8 + ["TIMED_OUT", "SURVIVED"])
        self.write_report("beta", ["KILLED"] * 9 + ["NO_COVERAGE"], mutated_class="p.Beta")

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        lines = result.stdout.splitlines()
        alpha = next(line for line in lines if line.startswith("alpha")).split()
        beta = next(line for line in lines if line.startswith("beta")).split()
        self.assertEqual(["alpha", "10", "9", "1", "0", "1"], alpha, "mutations, detected, survived, "
                         "no coverage, timed out: a mutation that timed out is a detected one")
        self.assertEqual(["beta", "10", "9", "0", "1", "0"], beta)
        self.assertIn("mutation score: 90.00 % (18 of 20 detected), floor 85 %: met", result.stdout)

    def test_a_part_without_a_report_is_red_and_named(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("beta: no mutations.xml", result.stdout)

    def test_what_the_last_line_says_when_a_report_is_missing(self):
        cases = [("what was counted lies above the floor", {"alpha": ["KILLED"] * 10},
                  "mutation score: 100.00 % (10 of 10 detected) in what was counted, "
                  "floor 85 %: not shown, 1 problem above"),
                 ("what was counted lies below the floor", {"alpha": ["KILLED"] * 5 + ["SURVIVED"] * 5},
                  "mutation score: 50.00 % (5 of 10 detected) in what was counted, "
                  "floor 85 %: not shown, 1 problem above"),
                 ("nothing was counted", {},
                  "mutation score: none, no mutation was counted, floor 85 %: not shown, 2 problems above")]
        for name, reports, expected in cases:
            with self.subTest(name):
                shutil.rmtree(self.reports, True)
                self.two_parts()
                for part, statuses in reports.items():
                    self.write_report(part, statuses)

                result = run("floor", self.parts_file, self.reports)

                self.assertEqual(1, result.returncode, result.stdout + result.stderr)
                self.assertEqual(expected, result.stdout.splitlines()[-1])

    def test_no_report_at_all_is_red(self):
        self.two_parts()

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("alpha: no mutations.xml", result.stdout)
        self.assertIn("beta: no mutations.xml", result.stdout)

    def test_a_report_without_a_mutation_is_red(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_report("beta", [])

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("beta: its report holds no mutation", result.stdout)

    def test_a_report_that_does_not_say_what_was_detected_is_red(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Beta")
        report = self.reports / "pit-beta" / "mutations.xml"
        report.write_text(report.read_text().replace("detected='true' ", "", 3))

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("beta: 3 mutations do not say whether they were detected", result.stdout)

    def test_two_reports_for_one_part_are_red(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_report("alpha", ["KILLED"] * 10, folder="again")
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Beta")

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("alpha: 2 files mutations.xml", result.stdout)

    def test_a_report_of_a_class_the_part_does_not_name_is_red(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10, mutated_class="p.Beta")
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Beta")

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("alpha: p.Beta is none of its classes", result.stdout)

    def test_a_nested_class_counts_with_the_part_of_its_outer_class(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10, mutated_class="p.Alpha$Inner")
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Beta")

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_a_second_try_of_a_part_is_said(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Beta")
        (self.reports / "pit-beta" / "second-try.txt").write_text("p.SometimesRedTest.aTest()\n")

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("beta: second try, the run before any mutation was red in "
                      "p.SometimesRedTest.aTest()", result.stdout)


class NotDetectedTest(Workspace):
    """The mutations that were neither killed nor timed out, which a reader needs one by one (#327):
    each is a test to write or a reason to give in docs/COVERAGE_EXCEPTIONS.md"""

    def test_each_is_listed_with_its_part_class_line_method_and_mutator(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_mutations("beta", [mutation("p.Beta", "KILLED")] * 8 + [
            mutation("p.Beta$Inner", "NO_COVERAGE", line=7, method="close",
                     mutator="org.pitest.mutationtest.engine.gregor.mutators.VoidMethodCallMutator",
                     description="removed call to p/Beta::flush"),
            mutation("p.Beta", "SURVIVED", line=42, method="parse",
                     mutator="org.pitest.mutationtest.engine.gregor.mutators.NegateConditionalsMutator",
                     description="negated conditional")])

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        lines = result.stdout.splitlines()
        header = lines.index("not detected, by part, class and line: 2")
        self.assertEqual(["beta: survived p.Beta:42 in parse, NegateConditionalsMutator: negated conditional",
                          "beta: no coverage p.Beta$Inner:7 in close, VoidMethodCallMutator: "
                          "removed call to p/Beta::flush"], lines[header + 1:header + 3])
        self.assertTrue(lines[-1].startswith("mutation score: 90.00 % (18 of 20 detected)"), lines[-1])

    def test_what_is_listed_and_in_which_order(self):
        survived = "SURVIVED"
        cases = [
            ("every mutation detected, one of them timed out",
             {"alpha": [mutation("p.Alpha", "KILLED")] * 9 + [mutation("p.Alpha", "TIMED_OUT", line=3)],
              "beta": [mutation("p.Beta", "KILLED")] * 10},
             0, ["not detected, by part, class and line: none"]),
            ("by part, then class, then line as a number",
             {"alpha": [mutation("p.Alpha", "KILLED")] * 7 + [
                 mutation("p.AlphaTwo", survived, line=1), mutation("p.Alpha", survived, line=30),
                 mutation("p.Alpha", survived, line=4)],
              "beta": [mutation("p.Beta", "KILLED")] * 9 + [mutation("p.Beta", survived, line=2)]},
             1, ["not detected, by part, class and line: 4",
                 "alpha: survived p.Alpha:4 in method, MathMutator: replaced one thing with another",
                 "alpha: survived p.Alpha:30 in method, MathMutator: replaced one thing with another",
                 "alpha: survived p.AlphaTwo:1 in method, MathMutator: replaced one thing with another",
                 "beta: survived p.Beta:2 in method, MathMutator: replaced one thing with another"]),
            ("a part without a report lists nothing of it",
             {"alpha": [mutation("p.Alpha", "KILLED")] * 9 + [mutation("p.Alpha", survived, line=5)]},
             1, ["not detected, by part, class and line: 1",
                 "alpha: survived p.Alpha:5 in method, MathMutator: replaced one thing with another"]),
        ]
        for name, reports, code, expected in cases:
            with self.subTest(name):
                shutil.rmtree(self.reports, True)
                self.two_parts()
                for part, mutations in reports.items():
                    self.write_mutations(part, mutations)

                result = run("floor", self.parts_file, self.reports)

                self.assertEqual(code, result.returncode, result.stdout + result.stderr)
                lines = result.stdout.splitlines()
                header = next(index for index, line in enumerate(lines) if line.startswith("not detected"))
                self.assertEqual(expected, lines[header:header + len(expected)])
                self.assertFalse(any(line.startswith(("alpha: survived", "beta: survived", "alpha: timed"))
                                     for line in lines[header + len(expected):]), result.stdout)


class PartsTest(Workspace):

    def setUp(self):
        super().setUp()
        for name in ("p.Alpha", "p.Beta", "p.q.Gamma"):
            self.write_class(name)
        (self.sources / "p" / "package-info.java").write_text("package p;\n")
        (self.sources / "module-info.java").write_text("module m {}\n")

    def test_every_class_named_once_is_green(self):
        self.write_parts([{"name": "alpha", "targets": ["p.A*"]}, {"name": "beta", "targets": ["p.B*"]},
                          {"name": "q", "targets": ["p.q.*"]}])

        result = run("parts", self.parts_file, self.sources)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("3 parts, 3 classes", result.stdout)

    def test_what_makes_the_parts_wrong(self):
        whole = {"name": "q", "targets": ["p.q.*"]}
        cases = [
            ("a class no part names", [{"name": "alpha", "targets": ["p.A*"]}, whole],
             "p.Beta: named by no part"),
            ("a class two parts name", [{"name": "alpha", "targets": ["p.A*", "p.B*"]},
                                        {"name": "beta", "targets": ["p.B*"]}, whole],
             "p.Beta: named by more than one part"),
            ("a target that names no class", [{"name": "ab", "targets": ["p.A*", "p.B*", "p.Z*"]}, whole],
             "ab: p.Z* names no class"),
            ("mutators that leave one out", [
                {"name": "ab", "targets": ["p.A*", "p.B*"]},
                {"name": "q-one", "targets": ["p.q.*"], "mutators": ["MATH"]},
                {"name": "q-two", "targets": ["p.q.*"], "mutators": ["NEGATE_CONDITIONALS"]}],
             "q-one, q-two: VOID_METHOD_CALLS is in none of them"),
            ("a mutator in two parts of the same classes", [
                {"name": "ab", "targets": ["p.A*", "p.B*"]},
                {"name": "q-one", "targets": ["p.q.*"], "mutators": ["MATH", "NEGATE_CONDITIONALS"]},
                {"name": "q-two", "targets": ["p.q.*"], "mutators": ["MATH", "VOID_METHOD_CALLS"]}],
             "q-one, q-two: MATH is in more than one of them"),
            ("one part with fewer mutators than all", [
                {"name": "ab", "targets": ["p.A*", "p.B*"]},
                {"name": "q", "targets": ["p.q.*"], "mutators": ["MATH"]}],
             "q: NEGATE_CONDITIONALS is in none of them"),
            ("a mutator the file does not list", [
                {"name": "ab", "targets": ["p.A*", "p.B*"]},
                {"name": "q", "targets": ["p.q.*"], "mutators": MUTATORS + ["INCREMENTS"]}],
             "q: INCREMENTS is not one of the mutators"),
            ("two parts of one name", [{"name": "ab", "targets": ["p.A*", "p.B*"]},
                                       {"name": "ab", "targets": ["p.q.*"]}],
             "ab: the name of two parts"),
        ]
        for name, parts, expected in cases:
            with self.subTest(name):
                self.write_parts(parts)
                result = run("parts", self.parts_file, self.sources)
                self.assertEqual(1, result.returncode, result.stdout + result.stderr)
                self.assertIn(expected, result.stdout)

    def test_parts_that_split_the_mutators_of_the_same_classes_are_green(self):
        self.write_parts([
            {"name": "ab", "targets": ["p.A*", "p.B*"]},
            {"name": "q-one", "targets": ["p.q.*"], "mutators": ["MATH"]},
            {"name": "q-two", "targets": ["p.q.*"], "mutators": ["NEGATE_CONDITIONALS", "VOID_METHOD_CALLS"]}])

        result = run("parts", self.parts_file, self.sources)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)

    def test_a_pattern_is_read_with_its_case(self):
        self.write_parts([{"name": "upper", "targets": ["p.A*", "p.B*", "p.Q*"]}, {"name": "q", "targets": ["p.q.*"]}])

        result = run("parts", self.parts_file, self.sources)

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("upper: p.Q* names no class", result.stdout)
        self.assertNotIn("more than one part", result.stdout)


class MergeTest(Workspace):
    """The reports of the parts written as one mutations.xml, which the mutation ratchet reads (the
    floor keeps its own counts: the file is a second result of the same pass over the reports)"""

    def merged_file(self):
        return self.root / "merged" / "mutations.xml"

    def mutations_of(self, path):
        return [ET.tostring(element, encoding="unicode") for element in ET.parse(path).getroot().iter("mutation")]

    def test_every_mutation_of_every_part_is_in_the_file_once_and_unchanged(self):
        self.two_parts()
        alpha = [mutation("p.Alpha", "KILLED", line=3), mutation("p.Alpha", "SURVIVED", line=4, method="other"),
                 mutation("p.Alpha$Inner", "TIMED_OUT", line=9, description="a &lt;b&gt; &amp; c")]
        beta = [mutation("p.Beta", "NO_COVERAGE", line=1), mutation("p.Beta", "KILLED", line=1, method="other")]
        self.write_mutations("alpha", alpha)
        self.write_mutations("beta", beta)

        result = run("floor", self.parts_file, self.reports, self.merged_file())

        self.assertEqual(1, result.returncode, "the sum is 3 of 5, below the floor: " + result.stdout)
        expected = (self.mutations_of(self.reports / "pit-alpha" / "mutations.xml")
                    + self.mutations_of(self.reports / "pit-beta" / "mutations.xml"))
        self.assertEqual(5, len(expected))
        self.assertEqual(expected, self.mutations_of(self.merged_file()),
                         "the elements of the parts in the order of the parts, every attribute and child as it was")
        self.assertEqual("mutations", ET.parse(self.merged_file()).getroot().tag)

    def test_parts_of_the_same_classes_with_other_mutators_are_all_kept(self):
        self.write_parts([{"name": "node-math", "targets": ["p.Node*"], "mutators": ["MATH"]},
                          {"name": "node-calls", "targets": ["p.Node*"], "mutators": ["VOID_METHOD_CALLS"]}])
        calls = "org.pitest.mutationtest.engine.gregor.mutators.VoidMethodCallMutator"
        self.write_mutations("node-math", [mutation("p.Node", "KILLED", line=5)])
        self.write_mutations("node-calls", [mutation("p.Node", "KILLED", line=5, mutator=calls)])

        result = run("floor", self.parts_file, self.reports, self.merged_file())

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        merged = self.mutations_of(self.merged_file())
        self.assertEqual(2, len(merged))
        self.assertEqual(1, sum("MathMutator" in text for text in merged))
        self.assertEqual(1, sum("VoidMethodCallMutator" in text for text in merged))

    def test_a_part_without_a_report_is_still_red_and_no_file_is_written(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)

        result = run("floor", self.parts_file, self.reports, self.merged_file())

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertIn("beta: no mutations.xml", result.stdout)
        self.assertFalse(self.merged_file().exists(), "a file without a part would read as deleted mutants")

    def test_a_report_with_a_problem_leaves_no_file(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Alpha")

        result = run("floor", self.parts_file, self.reports, self.merged_file())

        self.assertEqual(1, result.returncode, result.stdout + result.stderr)
        self.assertFalse(self.merged_file().exists())

    def test_without_a_third_argument_no_file_is_written(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Beta")

        result = run("floor", self.parts_file, self.reports)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertFalse(self.merged_file().exists())

    def test_the_file_says_where_it_went(self):
        self.two_parts()
        self.write_report("alpha", ["KILLED"] * 10)
        self.write_report("beta", ["KILLED"] * 10, mutated_class="p.Beta")

        result = run("floor", self.parts_file, self.reports, self.merged_file())

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn(f"merged: 20 mutations of 2 parts written to {self.merged_file()}", result.stdout)


class MatrixTest(Workspace):

    def test_the_matrix_names_each_part_with_its_classes_and_its_mutators(self):
        self.write_parts([{"name": "alpha", "targets": ["p.A*", "p.B*"]},
                          {"name": "q-one", "targets": ["p.q.*"], "mutators": ["MATH"]}])

        result = run("matrix", self.parts_file)

        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertEqual(
            [{"name": "alpha", "targets": "p.A*,p.B*", "mutators": "MATH,NEGATE_CONDITIONALS,VOID_METHOD_CALLS"},
             {"name": "q-one", "targets": "p.q.*", "mutators": "MATH"}],
            json.loads(result.stdout))
        self.assertEqual(1, len(result.stdout.strip().splitlines()), "one line, for $GITHUB_OUTPUT")

    def test_a_parts_file_that_cannot_be_read_is_red_for_every_command(self):
        files = [("no floor", {"mutators": MUTATORS, "parts": [{"name": "a", "targets": ["p.A*"]}]}),
                 ("a floor above 100", {"floor": 101, "mutators": MUTATORS,
                                        "parts": [{"name": "a", "targets": ["p.A*"]}]}),
                 ("no part", {"floor": 85, "mutators": MUTATORS, "parts": []}),
                 ("a part without classes", {"floor": 85, "mutators": MUTATORS,
                                             "parts": [{"name": "a", "targets": []}]}),
                 ("a name that is no file name", {"floor": 85, "mutators": MUTATORS,
                                                  "parts": [{"name": "a/b", "targets": ["p.A*"]}]})]
        commands = [("matrix",), ("parts", self.sources), ("floor", self.reports)]
        for name, content in files:
            for command in commands:
                with self.subTest(name + ", " + command[0]):
                    self.parts_file.write_text(json.dumps(content))
                    result = run(command[0], self.parts_file, *command[1:])
                    self.assertEqual(1, result.returncode, result.stdout + result.stderr)
                    self.assertIn("mutation-parts.json", result.stdout + result.stderr)

    def test_an_unknown_command_changes_nothing_and_says_how_it_is_called(self):
        self.two_parts()
        before = self.parts_file.read_text()

        result = run("--help")

        self.assertEqual(2, result.returncode, result.stdout + result.stderr)
        self.assertIn("pit_floor.py matrix", result.stderr)
        self.assertEqual(before, self.parts_file.read_text())


if __name__ == "__main__":
    unittest.main()
