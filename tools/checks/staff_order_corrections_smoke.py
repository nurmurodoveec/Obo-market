"""Corrections of orders by the staff, over real HTTP on the packaged application (throwaway database).

Places orders the way a guest's browser does, then corrects them as the administrator: fewer of a
line, a line taken out, lines gathered, one order taken from new to completed, and the same
correction asked for many times at once. The orders, the employees and the roles it makes stay in
the database: orders, their revisions and the audit log can never be removed.
"""
import collections
import concurrent.futures as cf
import random

import lib

sql = lib.sql
tally = lib.Tally()
check = tally.check
why = lib.why
TAG = '%05d' % random.randrange(10 ** 5)
ORDERS = '/api/admin/orders'
BOX = int(sql("select price_uzs from product_prices pp join products p on p.id = pp.product_id "
              "where p.sku = 'SAMPLE-A01' and pp.unit = 'BOX' and pp.tier = 'RETAIL'"))
BLOCK = int(sql("select price_uzs from product_prices pp join products p on p.id = pp.product_id "
                "where p.sku = 'SAMPLE-A02' and pp.unit = 'BLOCK' and pp.tier = 'RETAIL'"))
FIRST = sql("select id from products where sku = 'SAMPLE-A01'")
SECOND = sql("select id from products where sku = 'SAMPLE-A02'")
statuses = collections.Counter()


def count(results):
    return dict(collections.Counter('%d %s' % (r[0], why(r)) for r in results))


def seen(result):
    statuses[result[0]] += 1
    return result


def line(position, quantity, gathered=0, source=None, **extra):
    return {'position': position, 'quantity': quantity, 'fulfilledQuantity': gathered,
            'fulfillmentSource': source, **extra}


def correct(client, order, version, lines, reason='Tekshiruv', **extra):
    body = {'expectedVersion': version, 'reason': reason, 'items': lines, **extra}
    return seen(client.call('POST', '%s/%s/corrections' % (ORDERS, order), body))


def move(client, order, version, status):
    return seen(client.call('POST', '%s/%s/transitions' % (ORDERS, order), {'expectedVersion': version, 'status': status}))


def stored(order):
    """Status, version, current revision and total, then each revision with its lines."""
    return sql(
        "select status || ' v' || version || ' r' || current_revision || ' ' || total_uzs || ' | ' || "
        "(select string_agg(r.revision || ':' || r.total_uzs || '=' || (select string_agg(i.position || 'x' || "
        "i.quantity || '/' || i.fulfilled_quantity, ',' order by i.position) from order_items i "
        "where i.order_id = r.order_id and i.revision = r.revision), ' ' order by r.revision) "
        "from order_revisions r where r.order_id = o.id) from orders o where id = '%s'" % order)


def recorded(order):
    return sql("select (select count(*) from order_events where order_id = '%s' and action = "
               "'ORDER_CORRECTED') || '/' || (select count(*) from audit_log where action = "
               "'ORDER_CORRECTED' and entity_id = '%s')" % (order, order))


def place():
    return lib.place_order(FIRST, name='Tuzatish %s' % TAG, quantity=3, more=[(SECOND, 'BLOCK', 2)])


admin = lib.administrator()
order = place()
one = order['id']
total = 3 * BOX + 2 * BLOCK
start = 'NEW v1 r1 %d | 1:%d=1x3/0,2x2/0' % (total, total)
check('an order of two lines as it was placed', stored(one) == start, stored(one))

# what is refused, and leaves the order as it was
both = [line(1, 3), line(2, 2)]
fewer = [line(1, 2), line(2, 2)]
check('a correction that changes nothing', why(correct(admin, one, 1, both)) == 'ORDER_UNCHANGED')
check('a correction that does not name every line once',
      why(correct(admin, one, 1, [line(1, 2)])) == 'ORDER_ITEMS_CHANGED'
      and why(correct(admin, one, 1, [line(1, 2), line(3, 2)])) == 'ORDER_ITEMS_CHANGED')
check('a line named twice', why(correct(admin, one, 1, [line(1, 2), line(1, 3)])) == 'INVALID_REQUEST')
check('no line left', why(correct(admin, one, 1, [line(1, 0), line(2, 0)])) == 'EMPTY_ORDER')
check('more gathered than ordered, or gathered from nowhere',
      why(correct(admin, one, 1, [line(1, 3, 4, 'STORE'), line(2, 2)])) == 'INVALID_REQUEST'
      and why(correct(admin, one, 1, [line(1, 3, 1), line(2, 2)])) == 'INVALID_REQUEST')
check('no reason, or spaces for one',
      why(seen(admin.call('POST', '%s/%s/corrections' % (ORDERS, one), {'expectedVersion': 1, 'items': fewer}))) == 'INVALID_REQUEST'
      and why(correct(admin, one, 1, fewer, reason='   ')) == 'INVALID_REQUEST')
check('a price, a unit or a variant for a line that stays',
      why(correct(admin, one, 1, [line(1, 2, unitPriceUzs='1000'), line(2, 2)])) == 'INVALID_REQUEST'
      and why(correct(admin, one, 1, [line(1, 2, unit='BLOCK'), line(2, 2)])) == 'INVALID_REQUEST'
      and why(correct(admin, one, 1, [line(1, 2, variantId=None), line(2, 2)])) == 'INVALID_REQUEST')
added = correct(admin, one, 1, fewer, operationId='6f1c2a9e-3b7d-4c58-9a10-2e4f6b8d0c13',
                additions=[{'productId': SECOND, 'variantId': None, 'unit': 'BOX', 'quantity': 1, 'expectedUnitPriceUzs': '1450000'}])
check('new lines', added[0] == 409 and why(added) == 'STOCK_COMMITTED_CORRECTION', str(added))
products = seen(admin.call('GET', '%s/%s/correction-products?query=sample&page=1' % (ORDERS, one)))
check('no products are offered for a new line', products[0] == 409 and why(products) == 'STOCK_COMMITTED_CORRECTION'
      and why(seen(admin.call('GET', '%s/%s/correction-products' % (ORDERS, FIRST)))) == 'NOT_FOUND'
      and why(seen(admin.call('GET', '%s/%s/correction-products?page=0' % (ORDERS, one)))) == 'INVALID_REQUEST', str(products))
large = seen(admin.call('POST', '%s/%s/corrections' % (ORDERS, one),
                        {'expectedVersion': 1, 'reason': 'x' * 2000, 'items': fewer, 'additions': [], 'pad': 'x' * 33000}))
check('a body over 32 KiB', large[0] == 413 and why(large) == 'REQUEST_TOO_LARGE', str(large)[:200])
guest = lib.Api()
tokenless = lib.Api()
tokenless.cookies = dict(admin.cookies)
check('nobody who is not signed in, and nothing without the CSRF token',
      correct(guest, one, 1, fewer)[0] in (401, 403) and why(correct(tokenless, one, 1, fewer)) == 'CSRF_INVALID')
check('none of these changed the order or was recorded', stored(one) == start and recorded(one) == '0/0', stored(one) + ' ' + recorded(one))

# fewer of a line
done = correct(admin, one, 1, fewer, reason='  Bir quti qolmagan  ')
total2 = 2 * BOX + 2 * BLOCK
item = done[1]['item'] if done[0] == 200 else {}
check('fewer of a line: a new revision, a new total and the next version',
      done[0] == 200 and item['totalUzs'] == str(total2) and item['version'] == 2 and item['currentRevision'] == 2
      and [l['quantity'] for l in item['items']] == [2, 2] and item['items'][0]['lineTotalUzs'] == str(2 * BOX), str(done)[:400])
check('the first revision is kept as it was',
      stored(one) == 'NEW v2 r2 %d | 1:%d=1x3/0,2x2/0 2:%d=1x2/0,2x2/0' % (total2, total, total2), stored(one))
last = item.get('events', [{}])[-1]
check('recorded with who, why and what the order came to',
      last.get('action') == 'ORDER_CORRECTED' and last.get('reason') == 'Bir quti qolmagan'
      and last.get('actor', {}).get('role') == 'ADMIN' and last.get('details', {}).get('beforeTotalUzs') == str(total)
      and last.get('details', {}).get('totalUzs') == str(total2) and recorded(one) == '1/1', str(last))
check('what each line is sold as and at is copied, not read again',
      sql("select count(distinct (sku_snapshot, name_uz_snapshot, unit, unit_price_uzs, pieces_per_box_snapshot)) "
          "from order_items where order_id = '%s' and position = 1" % one) == '1')
check('a correction decided on the older version', why(correct(admin, one, 1, [line(1, 1), line(2, 2)])) == 'ORDER_STALE')
listed = seen(admin.call('GET', ORDERS + '?search=' + order['number'][:20]))
check('the list shows the corrected total', listed[1]['items'][0]['totalUzs'] == str(total2) and listed[1]['items'][0]['remainingUzs'] == str(total2), str(listed)[:300])

# a line taken out
done = correct(admin, one, 2, [line(1, 2), line(2, 0)], reason='Ikkinchisi yo‘q')
check('a line with none left is taken out', done[0] == 200 and [l['position'] for l in done[1]['item']['items']] == [1]
      and done[1]['item']['totalUzs'] == str(2 * BOX), str(done)[:300])
check('and is no longer to be named', why(correct(admin, one, 3, [line(1, 1), line(2, 1)])) == 'ORDER_ITEMS_CHANGED')

# from new to completed
check('confirmed, gathering begun', move(admin, one, 3, 'CONFIRMED')[0] == 200 and move(admin, one, 4, 'PREPARING')[0] == 200)
check('not ready while nothing is gathered', why(move(admin, one, 5, 'READY')) == 'ORDER_NOT_PREPARED')
check('half gathered is a correction', correct(admin, one, 5, [line(1, 2, 1, 'STORE')])[0] == 200
      and why(move(admin, one, 6, 'READY')) == 'ORDER_NOT_PREPARED')
check('fully gathered', correct(admin, one, 6, [line(1, 2, 2, 'BOTH')])[0] == 200)
sheet = seen(admin.call('GET', '%s/%s/print' % (ORDERS, one)))
check('the sheet shows the lines as corrected', sheet[0] == 200 and [(l['quantity'], l['fulfilledQuantity'], l['fulfillmentSource'])
      for l in sheet[1]['item']['items']] == [(2, 2, 'BOTH')], str(sheet)[:300])
ready = move(admin, one, 7, 'READY')
check('ready now', ready[0] == 200 and ready[1]['item']['status'] == 'READY', str(ready)[:200])
check('a ready order may not be left partly gathered', why(correct(admin, one, 8, [line(1, 2, 1, 'BOTH')])) == 'ORDER_NOT_PREPARED')
check('but may lose a box and stay gathered', correct(admin, one, 8, [line(1, 1, 1, 'BOTH')])[0] == 200)
completed = move(admin, one, 9, 'COMPLETED')
check('completed', completed[0] == 200 and completed[1]['item']['status'] == 'COMPLETED' and completed[1]['item']['totalUzs'] == str(BOX), str(completed)[:200])
check('a completed order is corrected no more', why(correct(admin, one, 10, [line(1, 1, 0)])) == 'ORDER_TERMINAL')
check('five corrections, each recorded once', recorded(one) == '5/5' and stored(one).startswith('COMPLETED v10 r6 %d |' % BOX), stored(one) + ' ' + recorded(one))

# the same correction asked for many times at once
raced = place()['id']
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda _: correct(admin, raced, 1, fewer), range(6)))
print('   6 corrections of one order at once:', count(results))
check('exactly one correction is made', sum(r[0] == 200 for r in results) == 1
      and all(r[0] == 200 or why(r) in ('ORDER_STALE', 'ORDER_BUSY') for r in results)
      and stored(raced) == 'NEW v2 r2 %d | 1:%d=1x3/0,2x2/0 2:%d=1x2/0,2x2/0' % (total2, total, total2)
      and recorded(raced) == '1/1', stored(raced) + ' ' + recorded(raced))
torn = place()['id']
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda turn: correct(admin, torn, 1, fewer) if turn % 2 else move(admin, torn, 1, 'CONFIRMED'), range(6)))
print('   3 corrections and 3 confirmations of one order at once:', count(results), '→', stored(torn)[:22])
check('the order takes one of the two', sum(r[0] == 200 for r in results) == 1
      and (stored(torn).startswith('NEW v2 r2') and recorded(torn) == '1/1'
           or stored(torn).startswith('CONFIRMED v2 r1') and recorded(torn) == '0/0'), stored(torn) + ' ' + recorded(torn))

# employees
picker, _, _ = lib.employee(TAG + 'p', ['orders.read.all', 'orders.pick'])
refused = correct(picker, torn, 2, [line(1, 3, 3, 'STORE'), line(2, 2, 2, 'STORE')])
check('an employee does not correct an order, even one who may gather',
      refused[0] == 403 and why(refused) == 'FORBIDDEN', str(refused))
reader, _, _ = lib.employee(TAG + 'r', ['orders.read.all'])
check('nor one who may only read', correct(reader, torn, 2, fewer)[0] == 403
      and seen(reader.call('GET', '%s/%s/correction-products' % (ORDERS, torn)))[0] == 403)
check('but reads the order as corrected',
      seen(picker.call('GET', '%s/%s' % (ORDERS, one)))[1]['item']['totalUzs'] == str(BOX))

# the whole database
check('every order comes to its current revision, and every revision to its lines',
      sql("select count(*) from orders o join order_revisions r on r.order_id = o.id and r.revision = o.current_revision "
          "where o.total_uzs <> r.total_uzs") == '0'
      and sql("select count(*) from order_revisions r where r.total_uzs <> (select coalesce(sum(i.line_total_uzs), 0) "
              "from order_items i where i.order_id = r.order_id and i.revision = r.revision)") == '0')
check('nothing answered with a server error', not any(status >= 500 for status in statuses), str(dict(statuses)))
errors = lib.errors_logged()
if errors is not None:
    check('nothing logged as an error by the application', errors == 0, str(errors))
print('   answers by status:', dict(sorted(statuses.items())))
print('   left in the database: 3 orders, 2 employees and 2 roles of run', TAG)
tally.finish()
