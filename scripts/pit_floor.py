#!/usr/bin/env python3
"""The mutation testing run in parts, and its floor (#327, where pit_floor_test.py tests it).

One PIT run over every class of this project did not finish in 150 minutes, so
.github/workflows/mutation.yml runs it in parts, side by side. gradle/mutation-parts.json names the
mutators, the parts and the floor, and this script is what reads that file:

    pit_floor.py matrix <parts file>
        prints the parts as the matrix of the workflow, on one line
    pit_floor.py parts <parts file> <main sources>
        checks that every class is mutated by every mutator exactly once: it is named by one part,
        or by parts that name the same classes and split the mutators between them
    pit_floor.py floor <parts file> <reports> [<merged mutations.xml>]
        adds up the mutations.xml under <reports>/pit-<part> of every part, lists every mutation
        that was not detected, by part, class and line, and holds the sum to the floor; with the
        third argument it also writes the mutation elements of every part, in the order of the
        parts and unchanged, as one mutations.xml, for the mutation ratchet

A check that cannot check is red: a part without a report, a report without a mutation, a class
no part names and a parts file that cannot be read end with exit code 1, as a score below the
floor does. The script writes one file and only when it is asked to: the merged mutations.xml, and
only when no part has a problem, since a file without a part would read to the ratchet as that
part's deleted mutants.
"""

import fnmatch
import json
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

USAGE = __doc__.split("\n\n")[2]
PART_NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9-]*")
NOT_A_CLASS = ("package-info.java", "module-info.java")


class Unreadable(Exception):
    """The parts file says something this script cannot work with"""


def read_parts(parts_file):
    try:
        content = json.loads(Path(parts_file).read_text(encoding="utf-8"))
    except (OSError, ValueError) as problem:
        raise Unreadable(str(problem)) from problem
    floor = content.get("floor")
    if not isinstance(floor, (int, float)) or isinstance(floor, bool) or not 0 < floor <= 100:
        raise Unreadable("floor is no number above 0 and up to 100")
    mutators = content.get("mutators")
    if not mutators or len(set(mutators)) != len(mutators):
        raise Unreadable("mutators is empty or names one twice")
    parts = content.get("parts")
    if not parts:
        raise Unreadable("parts is empty")
    names = set()
    for part in parts:
        name = part.get("name", "")
        if not PART_NAME.fullmatch(name):
            raise Unreadable(f"'{name}' is no name of a part: letters, digits and hyphens")
        if name in names:
            raise Unreadable(f"{name}: the name of two parts")
        names.add(name)
        targets = part.get("targets")
        if not targets or any("[" in target for target in targets):
            raise Unreadable(f"{name}: no classes, or a pattern with '['")
    return floor, mutators, parts


def names_it(part, class_name):
    """Whether one of the part's patterns names the class; PIT reads a pattern with its case"""
    return any(fnmatch.fnmatchcase(class_name, target) for target in part["targets"])


def matrix(parts_file):
    _, mutators, parts = read_parts(parts_file)
    print(json.dumps([{"name": part["name"], "targets": ",".join(part["targets"]),
                       "mutators": ",".join(part.get("mutators", mutators))} for part in parts]))
    return 0


def groups_of(parts):
    """The parts that name the same classes, which have to split the mutators between them"""
    groups = {}
    for part in parts:
        groups.setdefault(frozenset(part["targets"]), []).append(part)
    return list(groups.values())


def mutator_problems(group, mutators):
    names = ", ".join(part["name"] for part in group)
    counted = {}
    problems = []
    for part in group:
        for mutator in part.get("mutators", mutators):
            if mutator not in mutators:
                problems.append(f"{part['name']}: {mutator} is not one of the mutators")
            counted[mutator] = counted.get(mutator, 0) + 1
    for mutator in mutators:
        if counted.get(mutator, 0) == 0:
            problems.append(f"{names}: {mutator} is in none of them")
        elif counted[mutator] > 1:
            problems.append(f"{names}: {mutator} is in more than one of them")
    return problems


def classes_under(sources):
    root = Path(sources)
    return sorted(".".join(path.relative_to(root).with_suffix("").parts)
                  for path in root.rglob("*.java") if path.name not in NOT_A_CLASS)


def check_parts(parts_file, sources):
    _, mutators, parts = read_parts(parts_file)
    groups = groups_of(parts)
    classes = classes_under(sources)
    problems = []
    for group in groups:
        problems.extend(mutator_problems(group, mutators))
    for part in parts:
        for target in part["targets"]:
            if not any(fnmatch.fnmatchcase(class_name, target) for class_name in classes):
                problems.append(f"{part['name']}: {target} names no class")
    for class_name in classes:
        named_by = sum(1 for group in groups if names_it(group[0], class_name))
        if named_by == 0:
            problems.append(f"{class_name}: named by no part")
        elif named_by > 1:
            problems.append(f"{class_name}: named by more than one part")
    if not classes:
        problems.append(f"no class under {sources}")
    for problem in problems:
        print(problem)
    print(f"{len(parts)} parts, {len(classes)} classes under {sources}, {len(problems)} problems")
    return 1 if problems else 0


def not_detected(part, mutation):
    """A mutation that was not detected as one line, with what sorts it: the class, the line, the
    rest. The line names what an entry of docs/COVERAGE_EXCEPTIONS.md names (#327)"""
    mutated_class = mutation.findtext("mutatedClass") or "?"
    line = mutation.findtext("lineNumber") or "?"
    mutator = (mutation.findtext("mutator") or "?").rsplit(".", 1)[-1]
    text = (f"{part['name']}: {(mutation.get('status') or '?').lower().replace('_', ' ')} "
            f"{mutated_class}:{line} in {mutation.findtext('mutatedMethod') or '?'}, "
            f"{mutator}: {mutation.findtext('description') or '?'}")
    return mutated_class, int(line) if line.isdigit() else -1, text


def count_report(part, report):
    """The mutations of one report by what became of them, the ones that were not detected, and
    what is wrong with the report"""
    counts = {"mutations": 0, "detected": 0, "survived": 0, "no coverage": 0, "timed out": 0}
    foreign = set()
    unsaid = 0
    missed = []
    elements = []
    for mutation in ET.parse(report).getroot().iter("mutation"):
        elements.append(mutation)
        status = mutation.get("status")
        if mutation.get("detected") == "false":
            missed.append(not_detected(part, mutation))
        counts["mutations"] += 1
        unsaid += mutation.get("detected") not in ("true", "false")
        counts["detected"] += mutation.get("detected") == "true"
        counts["survived"] += status == "SURVIVED"
        counts["no coverage"] += status == "NO_COVERAGE"
        counts["timed out"] += status == "TIMED_OUT"
        outer = (mutation.findtext("mutatedClass") or "").split("$", 1)[0]
        if not names_it(part, outer):
            foreign.add(outer)
    problems = [f"{part['name']}: {name} is none of its classes" for name in sorted(foreign)]
    if unsaid:
        problems.append(f"{part['name']}: {unsaid} mutations do not say whether they were detected")
    if counts["mutations"] == 0:
        problems.append(f"{part['name']}: its report holds no mutation")
    return counts, problems, [text for _, _, text in sorted(missed)], elements


def write_merged(path, mutations, parts):
    """The mutation elements of every part, in the order of the parts, as one mutations.xml: what
    the mutation ratchet reads (it takes the mutation elements and their children, nothing else)"""
    root = ET.Element("mutations")
    root.text = "\n"
    for mutation in mutations:
        mutation.tail = "\n"
        root.append(mutation)
    target = Path(path)
    target.parent.mkdir(parents=True, exist_ok=True)
    ET.ElementTree(root).write(target, encoding="UTF-8", xml_declaration=True)
    print(f"merged: {len(mutations)} mutations of {parts} parts written to {path}")


def floor(parts_file, reports, merged=None):
    wanted, _, parts = read_parts(parts_file)
    total = {"mutations": 0, "detected": 0, "survived": 0, "no coverage": 0, "timed out": 0}
    problems = []
    notes = []
    missed = []
    merged_mutations = []
    print(f"{'part':<40}{'mutations':>10}{'detected':>10}{'survived':>10}{'no coverage':>13}{'timed out':>11}")
    for part in parts:
        directory = Path(reports) / ("pit-" + part["name"])
        found = sorted(directory.rglob("mutations.xml")) if directory.is_dir() else []
        if len(found) != 1:
            problems.append(f"{part['name']}: {'no' if not found else len(found)} "
                            f"{'mutations.xml' if not found else 'files mutations.xml'} under {directory}")
            continue
        try:
            counts, wrong, not_detected_here, elements = count_report(part, found[0])
        except ET.ParseError as broken:
            problems.append(f"{part['name']}: {found[0]} cannot be read: {broken}")
            continue
        problems.extend(wrong)
        missed.extend(not_detected_here)
        merged_mutations.extend(elements)
        for second_try in sorted(directory.rglob("second-try.txt")):
            tests = ", ".join(second_try.read_text(encoding="utf-8").split())
            notes.append(f"{part['name']}: second try, the run before any mutation was red in {tests}")
        print(f"{part['name']:<40}" + "".join(
            f"{counts[column]:>{width}}" for column, width in
            (("mutations", 10), ("detected", 10), ("survived", 10), ("no coverage", 13), ("timed out", 11))))
        for column in total:
            total[column] += counts[column]
    print(f"{'all':<40}" + "".join(
        f"{total[column]:>{width}}" for column, width in
        (("mutations", 10), ("detected", 10), ("survived", 10), ("no coverage", 13), ("timed out", 11))))
    print(f"not detected, by part, class and line: {len(missed) or 'none'}")
    for line in missed:
        print(line)
    for line in notes + problems:
        print(line)
    if merged and not problems:
        write_merged(merged, merged_mutations, len(parts))
    ending, met = last_line(total, wanted, len(problems))
    print(ending)
    return 0 if met else 1


def last_line(total, wanted, problems):
    """What the run ends with, and whether it is green.

    Only the sum of every part shows the floor: with a problem the line says "not shown" and gives
    the score of what was counted, never "not met", which a reader takes for a score that fell.
    """
    if total["mutations"]:
        score = (f"mutation score: {100 * total['detected'] / total['mutations']:.2f} % "
                 f"({total['detected']} of {total['mutations']} detected)")
    else:
        score = "mutation score: none, no mutation was counted"
    if problems:
        counted = " in what was counted" if total["mutations"] else ""
        return (f"{score}{counted}, floor {wanted:g} %: not shown, "
                f"{problems} {'problem' if problems == 1 else 'problems'} above"), False
    met = total["mutations"] > 0 and total["detected"] * 100 >= wanted * total["mutations"]
    needed = -(-wanted * total["mutations"] // 100)
    return (f"{score}, floor {wanted:g} %: {'met' if met else 'not met'}, "
            f"{total['detected'] - needed:+g} mutations against the {needed:g} the floor asks for"), met


def main(arguments):
    commands = {"matrix": (matrix, 1, 1), "parts": (check_parts, 2, 2), "floor": (floor, 2, 3)}
    if (not arguments or arguments[0] not in commands
            or not commands[arguments[0]][1] <= len(arguments) - 1 <= commands[arguments[0]][2]):
        print(USAGE, file=sys.stderr)
        return 2
    try:
        return commands[arguments[0]][0](*arguments[1:])
    except Unreadable as problem:
        print(f"{Path(arguments[1]).name}: {problem}")
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
