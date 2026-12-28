"""Orders as the staff handle them, over real HTTP on the packaged application (throwaway database).

Places orders the way a guest's browser does, then reads and moves them as the administrator and
as employees with different roles, with simultaneous requests. The orders, the employees and the
roles it makes stay in the database: orders and the audit log can never be removed.
"""
import collections
import concurrent.futures as cf
import random
import sys

import lib

sql = lib.sql
tally = lib.Tally()
check = tally.check
why = lib.why
TAG = '%05d' % random.randrange(10 ** 5)
ORDERS = '/api/admin/orders'
PRODUCT = sql("select id from products where sku = 'SAMPLE-A01'")
statuses = collections.Counter()


def count(results):
    return dict(collections.Counter('%d %s' % (r[0], why(r)) for r in results))


def seen(result):
    statuses[result[0]] += 1
    return result


def move(client, order, version, status, reason=None):
    body = {'expectedVersion': version, 'status': status}
    if reason is not None:
        body['reason'] = reason
    return seen(client.call('POST', '%s/%s/transitions' % (ORDERS, order), body))


def stored(order):
    return sql("select status || ' v' || version from orders where id = '%s'" % order)


def recorded(order):
    return sql("select (select count(*) from order_events where order_id = '%s' and action = "
               "'ORDER_STATUS_CHANGED') || '/' || (select count(*) from audit_log where "
               "entity_type = 'Order' and entity_id = '%s')" % (order, order))


admin = lib.administrator()
before = seen(admin.call('GET', '/api/admin/overview'))
check('the administrator reads the overview', before[0] == 200, str(before))

name = 'Sinov %s' % TAG
first = lib.place_order(PRODUCT, name=name)
driven = lib.place_order(PRODUCT, 'DRIVER', name=name, quantity=2)
raced = lib.place_order(PRODUCT, name=name)
torn = lib.place_order(PRODUCT, name=name)
ids = [first['id'], driven['id'], raced['id'], torn['id']]
one = '%s/%s' % (ORDERS, first['id'])

# reading
after = seen(admin.call('GET', '/api/admin/overview'))
check('four new orders are counted', after[1]['item']['newOrders'] == before[1]['item']['newOrders'] + 4, str(after))
found = seen(admin.call('GET', ORDERS + '?search=' + first['number'].lower()[:16]))
check('an order is found by part of its number, whatever the case',
      found[0] == 200 and [item['id'] for item in found[1]['items']] == [first['id']], str(found)[:300])
mine = seen(admin.call('GET', ORDERS + '?status=NEW&sort=total_desc&limit=100&search=Sinov%20' + TAG))
check('found by the name left with them, the largest first',
      [item['id'] for item in mine[1]['items']][0] == driven['id'] and mine[1]['pagination']['total'] == 4, str(mine)[:300])
check('the administrator is told what was paid',
      all(item['paidUzs'] == '0' and item['remainingUzs'] == item['totalUzs'] for item in mine[1]['items']))
paged = seen(admin.call('GET', ORDERS + '?limit=1&page=2&search=Sinov%20' + TAG))
check('the list comes in pages', len(paged[1]['items']) == 1 and paged[1]['pagination']['totalPages'] == 4, str(paged)[:300])
check('a parameter it does not know is refused',
      why(seen(admin.call('GET', ORDERS + '?colour=red'))) == 'INVALID_REQUEST'
      and why(seen(admin.call('GET', ORDERS + '?sort=random'))) == 'INVALID_REQUEST')
detail = seen(admin.call('GET', one))
check('one order with its line and how it began',
      detail[0] == 200 and detail[1]['item']['version'] == 1 and detail[1]['item']['items'][0]['sku'] == 'SAMPLE-A01'
      and [event['action'] for event in detail[1]['item']['events']] == ['ORDER_CREATED'], str(detail)[:400])
check('no such order', why(seen(admin.call('GET', ORDERS + '/' + PRODUCT))) == 'NOT_FOUND'
      and why(seen(admin.call('GET', ORDERS + '/not-an-id'))) == 'INVALID_REQUEST')
check('no sheet for an order that is not confirmed', why(seen(admin.call('GET', one + '/print'))) == 'ORDER_NOT_CONFIRMED')

# who may
guest = lib.Api()
check('nobody who is not signed in', seen(guest.call('GET', ORDERS))[0] == 401 and seen(guest.call('GET', one))[0] == 401
      and move(guest, first['id'], 1, 'CONFIRMED')[0] in (401, 403))
tokenless = lib.Api()
tokenless.cookies = dict(admin.cookies)
check('a change without the CSRF token', why(move(tokenless, first['id'], 1, 'CONFIRMED')) == 'CSRF_INVALID' and stored(first['id']) == 'NEW v1')

# one order, step by step
confirmed = move(admin, first['id'], 1, 'CONFIRMED')
check('confirmed', confirmed[0] == 200 and confirmed[1]['item']['status'] == 'CONFIRMED' and confirmed[1]['item']['version'] == 2
      and stored(first['id']) == 'CONFIRMED v2', str(confirmed)[:300])
check('the change is in the order’s events and in the audit log', recorded(first['id']) == '1/1', recorded(first['id']))
check('the sheet can be read now', seen(admin.call('GET', one + '/print'))[0] == 200)
check('a change decided on the older version', why(move(admin, first['id'], 1, 'PREPARING')) == 'ORDER_STALE')
check('a step cannot be skipped or taken back', why(move(admin, first['id'], 2, 'READY')) == 'INVALID_TRANSITION'
      and why(move(admin, first['id'], 2, 'NEW')) == 'INVALID_TRANSITION' and stored(first['id']) == 'CONFIRMED v2')
check('gathering begins', move(admin, first['id'], 2, 'PREPARING')[0] == 200 and stored(first['id']) == 'PREPARING v3')
check('not ready until every line is gathered', why(move(admin, first['id'], 3, 'READY')) == 'ORDER_NOT_PREPARED' and stored(first['id']) == 'PREPARING v3')
check('no cancelling without a reason', why(move(admin, first['id'], 3, 'CANCELLED')) == 'INVALID_REQUEST'
      and why(move(admin, first['id'], 3, 'CANCELLED', '   ')) == 'INVALID_REQUEST')
cancelled = move(admin, first['id'], 3, 'CANCELLED', 'Mijoz voz kechdi')
check('cancelled with a reason', cancelled[0] == 200 and stored(first['id']) == 'CANCELLED v4'
      and cancelled[1]['item']['events'][-1]['reason'] == 'Mijoz voz kechdi', str(cancelled)[:300])
check('nothing more happens to a closed order', why(move(admin, first['id'], 4, 'CONFIRMED')) == 'ORDER_TERMINAL'
      and why(seen(admin.call('GET', one + '/print'))) == 'ORDER_NOT_CONFIRMED' and recorded(first['id']) == '3/3', recorded(first['id']))

# the same thing asked many times at once
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda _: move(admin, raced['id'], 1, 'CONFIRMED'), range(6)))
print('   6 confirmations of one order at once:', count(results))
check('exactly one confirmation is made', sum(r[0] == 200 for r in results) == 1
      and all(r[0] == 200 or why(r) in ('ORDER_STALE', 'ORDER_BUSY') for r in results)
      and stored(raced['id']) == 'CONFIRMED v2' and recorded(raced['id']) == '1/1', stored(raced['id']) + ' ' + recorded(raced['id']))
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(
        lambda turn: move(admin, torn['id'], 1, *(('CONFIRMED',) if turn % 2 else ('CANCELLED', 'Bir vaqtda'))), range(6)))
print('   3 confirmations and 3 cancellations of one order at once:', count(results), '→', stored(torn['id']))
check('the order ends as one of the two, recorded once', sum(r[0] == 200 for r in results) == 1
      and stored(torn['id']) in ('CONFIRMED v2', 'CANCELLED v2') and recorded(torn['id']) == '1/1', stored(torn['id']) + ' ' + recorded(torn['id']))

# employees
reader, _, _ = lib.employee(TAG + 'a', ['orders.read.all', 'orders.update'])
listed = seen(reader.call('GET', ORDERS + '?limit=100&search=Sinov%20' + TAG))
check('an employee who may see all orders sees them, without the money',
      listed[0] == 200 and listed[1]['pagination']['total'] == 4 and all('paidUzs' not in item for item in listed[1]['items']), str(listed)[:300])
check('and reads one, and its sheet', seen(reader.call('GET', '%s/%s' % (ORDERS, driven['id'])))[0] == 200
      and seen(reader.call('GET', '%s/%s/print' % (ORDERS, raced['id'])))[0] == 200)
refused = move(reader, driven['id'], 1, 'CONFIRMED')
check('but does not move an order, whatever the role allows',
      refused[0] == 403 and why(refused) == 'FORBIDDEN' and stored(driven['id']) == 'NEW v1', str(refused))
check('and is not shown the overview', seen(reader.call('GET', '/api/admin/overview'))[0] == 403)
own, _, _ = lib.employee(TAG + 'b', ['orders.read.own'])
listed = seen(own.call('GET', ORDERS + '?limit=100'))
check('an employee who may see only their own orders sees none of these',
      listed[0] == 200 and listed[1]['pagination']['total'] == 0
      and why(seen(own.call('GET', '%s/%s' % (ORDERS, driven['id'])))) == 'NOT_FOUND', str(listed)[:300])
nobody, _, _ = lib.employee(TAG + 'c', ['orders.pick'])
check('an employee whose roles say nothing about seeing orders sees none',
      why(seen(nobody.call('GET', ORDERS))) == 'FORBIDDEN' and why(seen(nobody.call('GET', '%s/%s' % (ORDERS, driven['id'])))) == 'FORBIDDEN'
      and why(move(nobody, driven['id'], 1, 'CONFIRMED')) == 'FORBIDDEN')

check('nothing answered with a server error', not any(status >= 500 for status in statuses), str(dict(statuses)))
errors = lib.errors_logged()
if errors is not None:
    check('nothing logged as an error by the application', errors == 0, str(errors))
print('   answers by status:', dict(sorted(statuses.items())))
print('   left in the database: 4 orders, 3 employees and 3 roles of run', TAG)
tally.finish()
