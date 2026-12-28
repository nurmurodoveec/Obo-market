"""Checks that the frontend's tests notice a change to the code: applies each mutation from a
list, runs the named test file with Vitest and puts the code back.

    cd frontend && python3 ../tools/mutation/frontend.py list.json          # run them
    cd frontend && python3 ../tools/mutation/frontend.py --dry list.json    # only check the texts

The list is JSON: `[[name, path under frontend/, text to replace, replacement, test file], ...]`.
The text to replace must be in the file exactly once (Prettier may have moved it: `--dry` finds
those before a long run). Do not run it while a browser check is open on the dev server: every
mutation reloads the page there.

Each line of the answer is CAUGHT (the tests failed, as they should) or SURVIVED (the tests
passed: a test is missing, the code is redundant, or the change is one no test can see; say
which, do not leave it).
"""

import json
import pathlib
import subprocess
import sys


def run(name, path, old, new, test):
    file = pathlib.Path(path)
    source = file.read_text(encoding='utf-8')
    file.write_text(source.replace(old, new), encoding='utf-8')
    try:
        code = subprocess.run(['npx', 'vitest', 'run', test], capture_output=True).returncode
    finally:
        file.write_text(source, encoding='utf-8')
    print(('CAUGHT   ' if code != 0 else 'SURVIVED ') + name, flush=True)


if __name__ == '__main__':
    arguments = [argument for argument in sys.argv[1:] if argument != '--dry']
    if len(arguments) != 1:
        raise SystemExit(__doc__)
    mutations = json.load(open(arguments[0], encoding='utf-8'))
    unmatched = [(name, pathlib.Path(path).read_text(encoding='utf-8').count(old))
                 for name, path, old, _, _ in mutations
                 if pathlib.Path(path).read_text(encoding='utf-8').count(old) != 1]
    for name, count in unmatched:
        print('NOT ONCE (%d) %s' % (count, name))
    if unmatched or '--dry' in sys.argv:
        raise SystemExit(1 if unmatched else 0)
    for mutation in mutations:
        run(*mutation)
