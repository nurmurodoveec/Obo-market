"""Checks that the backend's tests notice a change to the code: applies each mutation from a list
to a copy of the repository, runs the named test class and puts the code back.

    python3 tools/mutation/backend.py list.json

The list is JSON: `[[name, path under backend/, text to replace, replacement, test class], ...]`.
A class whose name ends in `Test` is run as a unit test, any other as an integration test
(which needs the test database: `OBO_TEST_DB_URL`, `OBO_TEST_DB_USER`).

It works in a copy (`OBO_MUTATION_WORK`, by default a `obo-mutation-work` directory beside the
system's temporary files), made anew on every run, so the working tree is never touched.

Each line of the answer is one of:
    CAUGHT    the tests failed, as they should
    MISSED    the tests passed: a test is missing, the code is redundant, or the change is one
              no test can see (say which, do not leave it)
    COMPILE   the mutation does not compile: rewrite it
    NOTFOUND  the text to replace is not in the file (formatting may have moved it)
"""

import json
import os
import pathlib
import re
import shutil
import subprocess
import sys
import tempfile

REPOSITORY = pathlib.Path(__file__).resolve().parents[2]
WORK = pathlib.Path(os.environ.get(
    'OBO_MUTATION_WORK', pathlib.Path(tempfile.gettempdir()) / 'obo-mutation-work'))
MAVEN = os.environ.get('OBO_MAVEN', './mvnw')


def copy_repository():
    shutil.rmtree(WORK, ignore_errors=True)
    shutil.copytree(REPOSITORY, WORK, ignore=shutil.ignore_patterns(
        '.git', 'node_modules', 'frontend', 'target', 'out', '__pycache__'))


def run(name, path, old, new, tests):
    backend = WORK / 'backend'
    file = backend / path
    source = file.read_text(encoding='utf-8')
    if old not in source:
        print('NOTFOUND ' + name, flush=True)
        return
    file.write_text(source.replace(old, new, 1), encoding='utf-8')
    try:
        command = [MAVEN, '-B', '-q', '-o', 'verify', '-Dspotless.check.skip=true']
        if tests.endswith('Test'):
            command += ['-Dtest=' + tests, '-DskipITs']
        else:
            command += ['-Dtest=NoSuchTest', '-Dsurefire.failIfNoSpecifiedTests=false',
                        '-Dit.test=' + tests, '-Dfailsafe.failIfNoSpecifiedTests=false']
        done = subprocess.run(command, cwd=backend, capture_output=True, text=True)
        output = done.stdout + done.stderr
        failed = sorted(set(re.findall(r'ERROR\]   (\S+?)[: ]', output)))
        verdict = ('COMPILE  ' if 'COMPILATION ERROR' in output
                   else 'CAUGHT   ' if done.returncode else 'MISSED   ')
        print(verdict + name + '  ' + ' '.join(failed[:3]), flush=True)
    finally:
        file.write_text(source, encoding='utf-8')


if __name__ == '__main__':
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    copy_repository()
    for mutation in json.load(open(sys.argv[1], encoding='utf-8')):
        run(*mutation)
