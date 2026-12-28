"""Many requests of one session at once: how long they take, how many are refused, and how many
transactions the database made start over (counted in the backend's log, `OBO_CHECK_LOG`).

Two measurements: bursts on a session marked as used a moment ago, and the first burst after the
mark is over a minute old (the session is made older by SQL each round). Run it twice and read
the second run: a JVM that has just started answers about twice as slowly.
"""
import collections
import concurrent.futures as cf
import os
import pathlib
import statistics
import time

import lib

ROUNDS = 10


def collisions():
    """Transactions refused with 40001 so far, or 0 when no log was named."""
    log = os.environ.get('OBO_CHECK_LOG')
    return pathlib.Path(log).read_text(errors='replace').count('could not serialize') if log else 0


def timed(client, path):
    started = time.perf_counter()
    result = client.call('GET', path)
    return result[0], lib.why(result), (time.perf_counter() - started) * 1000


moment = lib.sql('select now()')
admin = lib.administrator()
session = lib.sql(
    "select id from auth_sessions where created_at >= '%s' order by created_at desc limit 1" % moment)
product = '/api/admin/products/' + lib.sql("select id from products where sku='SAMPLE-A01'")

for _ in range(10):
    timed(admin, product)
alone = [timed(admin, product)[2] for _ in range(30)]
print('one at a time: median %.0f ms, slowest %.0f ms' % (statistics.median(alone), max(alone)))

for path, label in ((product, 'product read'), ('/api/auth/session', 'session read')):
    for at_once in (5, 20, 40):
        answers = collections.Counter()
        times = []
        before = collisions()
        for _ in range(ROUNDS):
            with cf.ThreadPoolExecutor(at_once) as pool:
                results = list(pool.map(lambda _: timed(admin, path), range(at_once)))
            for status, code, milliseconds in results:
                answers['%d %s' % (status, code)] += 1
                times.append(milliseconds)
        time.sleep(0.3)
        print('%s, %d at once x %d rounds: %s | median %.0f ms, slowest %.0f ms | started over: %d' % (
            label, at_once, ROUNDS, dict(answers), statistics.median(times), max(times),
            collisions() - before))

# The first burst after the minute: the row's own rule lets last_seen_at only move forward, so
# the session is made older whole, with that rule switched off for the one statement.
answers = collections.Counter()
before = collisions()
marked = 0
for _ in range(ROUNDS):
    lib.sql("alter table auth_sessions disable trigger user; update auth_sessions set "
            "created_at = created_at - interval '70 seconds', last_seen_at = now() - interval "
            "'70 seconds' where id = '%s'; alter table auth_sessions enable trigger user" % session)
    with cf.ThreadPoolExecutor(20) as pool:
        results = list(pool.map(lambda _: admin.call('GET', product), range(20)))
    for result in results:
        answers[str(result[0])] += 1
    marked += lib.sql("select last_seen_at > now() - interval '5 seconds' from auth_sessions "
                      "where id = '%s'" % session) == 't'
time.sleep(0.3)
print('20 at once, session last marked 70 s before, x %d rounds: %s | marked again in %d rounds '
      '| started over: %d' % (ROUNDS, dict(answers), marked, collisions() - before))
