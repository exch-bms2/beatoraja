"""Prints the functions of LR2f.cpp that loading, judging and gauges reach, verbatim and in file order.

Usage: extract.py LR2f.cpp > functions.inc
LR2f.cpp is the whole of LR2 in one Windows-only file, so it cannot be compiled as it is.
"""
import re
import sys

ROOTS = """InitGameplay ParseBmsFile ProcNoteOnTiming
InitTimer SetTimeLapse SetManualTimerFlag SetManualTimer""".split()
# Not followed: scenes, files, network and scores, none of which affects judging. oracle.cpp stubs those that are called.
EXCLUDED = set("""PlaySound LoadSound ReleaseSound StopSound ApplySoundFX AddReplayData LoadBmsResource
GetRandomFile FindAltSound FindAltImage InitJudgeQueue ResetJudgeQueue AddJudgeQueue DealJudgeFromQueue SetScore
Init ProcS_Play""".split())
START = re.compile(r"^(?!#|//|\}|(?:typedef|struct|namespace|using|extern|else|return)\b)\w[\w\s*&:<>,~]*?(\w+)\s*\(")

lines = open(sys.argv[1], encoding="utf-8-sig", errors="replace").read().split("\n")
bodies, order = {}, []
i = 0
while i < len(lines):
    match = START.match(lines[i])
    if match and not lines[i].split("//")[0].rstrip().endswith(";"):
        end = i
        while not lines[end].startswith("}") and not (end == i and "}" in lines[end]):
            end += 1
        bodies.setdefault(match[1], []).append("\n".join(lines[i:end + 1]))
        order.append(match[1])
        i = end
    i += 1

needed, pending = set(), list(ROOTS)
while pending:
    name = pending.pop()
    if name in needed or name in EXCLUDED or name not in bodies:
        continue
    needed.add(name)
    for body in bodies[name]:
        pending += re.findall(r"\b(\w+)\s*\(", body) + re.findall(r"\bCMP_\w+", body)  # calls and qsort comparators
missing = [name for name in ROOTS if name not in needed]
if missing:
    sys.exit("not found in " + sys.argv[1] + ": " + " ".join(missing))

table = re.search(r"^unsigned char channelConvert\[\].*?\};", "\n".join(lines), re.M | re.S)
print(table[0])
for name in dict.fromkeys(order):
    if name in needed:
        print("\n".join(bodies[name]))
