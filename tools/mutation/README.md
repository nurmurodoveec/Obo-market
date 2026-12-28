# Mutation checks

A test that passes proves little until it has been seen to fail. For every piece of new code we
change the code on purpose, one small change at a time, and look whether a test notices.

- `backend.py list.json` — in a copy of the repository, with Maven. See the top of the file.
- `frontend.py list.json` — in `frontend/`, with Vitest. See the top of the file.
- `example-backend.json`, `example-frontend.json` — what a list looks like.

A list is written for the change at hand and thrown away afterwards; the pull request says how
many mutations there were and what happened to each kind:

- **caught** as written;
- **caught after a test was added** (say which behaviour had no test);
- **showed redundant code**, which was removed (a condition that can never matter);
- **equivalent** (the change cannot be seen from outside, for example a check made twice); say
  why.

Nothing is left as "survived".
