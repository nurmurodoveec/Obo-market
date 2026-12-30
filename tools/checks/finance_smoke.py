"""Money received for orders, over real HTTP on the packaged application (throwaway database).

Makes a customer, places orders as that customer and as a guest, completes them as the
administrator and records them as paid for: in full, in part, on credit; the same operation sent
again and many times at once; many operations for one order at once. Then reads the money back the
way the finance screens do. The customer, the orders, the payments, the movements and the employee
it makes stay in the database: money records and the audit log can never be removed.
"""
import collections
import concurrent.futures as cf
import datetime
import random
import uuid

import lib

sql = lib.sql
tally = lib.Tally()
check = tally.check
why = lib.why
TAG = '%05d' % random.randrange(10 ** 5)
FINANCE = '/api/admin/finance'
BOX = int(sql("select price_uzs from product_prices pp join products p on p.id = pp.product_id "
              "where p.sku = 'SAMPLE-A01' and pp.unit = 'BOX' and pp.tier = 'WHOLESALE'"))
RETAIL = int(sql("select price_uzs from product_prices pp join products p on p.id = pp.product_id "
                 "where p.sku = 'SAMPLE-A01' and pp.unit = 'BOX' and pp.tier = 'RETAIL'"))
PRODUCT = sql("select id from products where sku = 'SAMPLE-A01'")
statuses = collections.Counter()


def count(results):
    return dict(collections.Counter('%d %s' % (r[0], why(r)) for r in results))


def seen(result):
    statuses[result[0]] += 1
    return result


def moment(seconds=-60):
    at = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(seconds=seconds)
    return at.strftime('%Y-%m-%dT%H:%M:%SZ')


def instructions(mode, paid, version, method='CASH', at=None, revision=2, operation=None, **extra):
    """A settlement decided on a version of an order; a completed order of these checks is at its
    second revision, the first correction having gathered its lines."""
    nothing = paid == 0
    return {'operationId': operation or str(uuid.uuid4()), 'confirmed': True, 'expectedVersion': version,
            'expectedRevision': revision, 'mode': mode, 'paidUzs': str(paid),
            'method': None if nothing else method, 'receivedAt': None if nothing else at or moment(), **extra}


def settle(client, order, body):
    return seen(client.call('POST', '%s/orders/%s/settlement' % (FINANCE, order), body))


def get(client, path):
    return seen(client.call('GET', FINANCE + path))


def recorded(order):
    """The settlement, the payment, the charge and the audit rows kept for an order, then its version."""
    return sql(
        "select coalesce((select mode || ' ' || total_uzs || ' ' || initial_paid_uzs from order_settlements "
        "where order_id = o.id), 'none') || ' | paid ' || (select coalesce(sum(amount_uzs), 0) from order_payments "
        "where order_id = o.id) || ' x' || (select count(*) from order_payments where order_id = o.id) || "
        "' | charged ' || (select coalesce(sum(amount_uzs), 0) from customer_ledger where order_id = o.id) || "
        "' x' || (select count(*) from customer_ledger where order_id = o.id) || ' | audit ' || "
        "(select count(*) from audit_log where action = 'ORDER_SETTLED' and entity_id = o.id::text) || "
        "' | v' || o.version from orders o where o.id = '%s'" % order)


def balance(customer):
    return int(sql("select coalesce(sum(amount_uzs), 0) from customer_ledger where customer_id = '%s'" % customer))


admin = lib.administrator()
NAME = 'Moliya sinovi %s' % TAG
buyer, account = lib.customer(NAME, '97' + TAG + '%02d' % random.randrange(100))
CUSTOMER = account['customerId']
total = 2 * BOX


def completed(by=buyer):
    order = lib.place_order(PRODUCT, name='Moliya %s' % TAG, quantity=2, buyer=by)
    return lib.complete_order(admin, order['id'])


first = completed()
one = first['id']
V = first['version']
untouched = 'none | paid 0 x0 | charged 0 x0 | audit 0 | v%d' % V
check("a customer's order of two boxes at the customer's price, completed",
      first['status'] == 'COMPLETED' and first['totalUzs'] == str(total) and first['customer']['id'] == CUSTOMER
      and recorded(one) == untouched, str(first)[:300] + recorded(one))
read = get(admin, '/orders/' + one)
check('nothing paid and all of it remaining until it is recorded',
      read[0] == 200 and read[1]['item']['paidUzs'] == '0' and read[1]['item']['remainingUzs'] == str(total)
      and read[1]['item']['settlement'] is None and read[1]['item']['version'] == V
      and read[1]['item']['customerId'] == CUSTOMER, str(read)[:300])

# what is refused, and records nothing
good = instructions('FULL', total, V)
for name, change in (('no confirmation', {'confirmed': False}), ('an amount as a number', {'paidUzs': total}),
                     ('an unknown method', {'method': 'CHEQUE'}), ('a time with an offset', {'receivedAt': '2026-01-05T09:30:00+05:00'}),
                     ('no time for money received', {'receivedAt': None}), ('an unknown field', {'note': 'x'}),
                     ('an operation that is no id', {'operationId': 'x'}), ('version zero', {'expectedVersion': 0})):
    check('refused: ' + name, why(settle(admin, one, {**good, **change})) == 'INVALID_REQUEST')
check('refused: on credit with money, or paid with none',
      why(settle(admin, one, {**instructions('CREDIT', 0, V), 'method': 'CASH'})) == 'INVALID_REQUEST'
      and why(settle(admin, one, {**instructions('FULL', 0, V)})) == 'INVALID_REQUEST')
check('refused: decided on another version or revision',
      why(settle(admin, one, instructions('FULL', total, V - 1))) == 'ORDER_STALE'
      and why(settle(admin, one, instructions('FULL', total, V, revision=1))) == 'ORDER_STALE')
check('refused: an amount that does not fit the mode',
      why(settle(admin, one, instructions('FULL', total - 1, V))) == 'INVALID_SETTLEMENT'
      and why(settle(admin, one, instructions('PARTIAL', total, V))) == 'INVALID_SETTLEMENT'
      and why(settle(admin, one, instructions('PARTIAL', total + 1, V))) == 'INVALID_SETTLEMENT')
late = settle(admin, one, instructions('FULL', total, V, at=moment(600)))
check('refused: money received in the future', late[0] == 400 and why(late) == 'INVALID_PAYMENT_TIME', str(late))
check('refused: an order that does not exist, or an id that is none',
      why(settle(admin, str(uuid.uuid4()), good)) == 'NOT_FOUND' and why(settle(admin, 'x', good)) == 'INVALID_REQUEST')
open_order = lib.place_order(PRODUCT, name='Moliya %s' % TAG, buyer=buyer)['id']
early = settle(admin, open_order, instructions('FULL', BOX, 1, revision=1))
check('refused: an order that is not completed', early[0] == 409 and why(early) == 'ORDER_NOT_COMPLETED', str(early))
guest = lib.Api()
tokenless = lib.Api()
tokenless.cookies = dict(admin.cookies)
check('refused: nobody signed in, the customer, and nothing without the CSRF token',
      settle(guest, one, good)[0] in (401, 403) and why(settle(buyer, one, good)) == 'FORBIDDEN'
      and why(settle(tokenless, one, good)) == 'CSRF_INVALID')
check('none of these was recorded, and no operation of them is remembered',
      recorded(one) == untouched and recorded(open_order).startswith('none | paid 0 x0 | charged 0 x0 | audit 0')
      and why(get(admin, '/operations/' + good['operationId'])) == 'NOT_FOUND', recorded(one))

# in part: the rest is owed
part = instructions('PARTIAL', BOX // 2, V, method='CARD')
done = settle(admin, one, part)
owed = total - BOX // 2
payment = sql("select id from order_payments where order_id = '%s'" % one)
check('paid in part: a receipt naming the operation, the customer, the order and the payment',
      done == (200, {'operationId': part['operationId'], 'kind': 'SETTLEMENT', 'customerId': CUSTOMER,
                     'orderId': one, 'paymentId': payment, 'correctionId': None}), str(done))
check('a payment, a charge for the rest, a settlement and an audit row; the order has its next version',
      recorded(one) == 'PARTIAL %d %d | paid %d x1 | charged %d x1 | audit 1 | v%d' % (total, BOX // 2, BOX // 2, owed, V + 1),
      recorded(one))
read = get(admin, '/orders/' + one)[1]['item']
check('read back: what was paid, what remains, how it was recorded and by whom',
      read['paidUzs'] == str(BOX // 2) and read['remainingUzs'] == str(owed) and read['settlement']['mode'] == 'PARTIAL'
      and read['settlement']['actor']['label'] == lib.ADMIN_LOGIN and read['version'] == V + 1
      and [(p['amountUzs'], p['method'], p['operationId']) for p in read['payments']] == [(str(BOX // 2), 'CARD', part['operationId'])],
      str(read)[:400])
again = settle(admin, one, part)
check('the same operation again is answered as the first time and records nothing more',
      again == done and recorded(one).endswith('audit 1 | v%d' % (V + 1)), str(again) + recorded(one))
other = settle(admin, one, {**part, 'paidUzs': str(BOX // 2 + 1)})
check('the same operation with other instructions', other[0] == 409 and why(other) == 'IDEMPOTENCY_CONFLICT', str(other))
check('the operation is read back by its id', get(admin, '/operations/' + part['operationId']) == done)
twice = settle(admin, one, instructions('FULL', total, V + 1))
check('an order is recorded once', twice[0] == 409 and why(twice) == 'ORDER_SETTLED' and balance(CUSTOMER) == owed, str(twice))

# on credit, and in full
second = completed()
credit = settle(admin, second['id'], instructions('CREDIT', 0, second['version']))
check('on credit: no payment, all of it owed',
      credit[0] == 200 and credit[1]['paymentId'] is None
      and recorded(second['id']) == 'CREDIT %d 0 | paid 0 x0 | charged %d x1 | audit 1 | v%d' % (total, total, second['version'] + 1)
      and balance(CUSTOMER) == owed + total, str(credit) + recorded(second['id']))
third = completed()
full = settle(admin, third['id'], instructions('FULL', total, third['version'], method='TRANSFER'))
check('in full: a payment and nothing owed',
      full[0] == 200 and recorded(third['id']) == 'FULL %d %d | paid %d x1 | charged 0 x0 | audit 1 | v%d' % (total, total, total, third['version'] + 1)
      and balance(CUSTOMER) == owed + total, str(full) + recorded(third['id']))

# a guest's order
walk_in = lib.complete_order(admin, lib.place_order(PRODUCT, name='Mehmon %s' % TAG, quantity=2)['id'])
G = walk_in['version']
check("a guest's order cannot be owed",
      why(settle(admin, walk_in['id'], instructions('PARTIAL', RETAIL, G))) == 'GUEST_DEBT_FORBIDDEN'
      and why(settle(admin, walk_in['id'], instructions('CREDIT', 0, G))) == 'GUEST_DEBT_FORBIDDEN')
paid = settle(admin, walk_in['id'], instructions('FULL', 2 * RETAIL, G))
check("a guest's order paid in full names no customer",
      paid[0] == 200 and paid[1]['customerId'] is None
      and recorded(walk_in['id']) == 'FULL %d %d | paid %d x1 | charged 0 x0 | audit 1 | v%d' % (2 * RETAIL, 2 * RETAIL, 2 * RETAIL, G + 1),
      str(paid) + recorded(walk_in['id']))

# the customer's account, as the finance screens read it
debt = owed + total
listed = get(admin, '/customers?search=' + TAG)
check('the customer is found by part of the name, with what they owe',
      listed[0] == 200 and [(c['id'], c['displayName'], c['balanceUzs']) for c in listed[1]['items']] == [(CUSTOMER, NAME, str(debt))]
      and listed[1]['pagination']['total'] == 1, str(listed)[:300])
by_phone = get(admin, '/customers?search=' + account['phone'][-7:])
check('and by part of the phone number', by_phone[0] == 200 and CUSTOMER in [c['id'] for c in by_phone[1]['items']], str(by_phone)[:200])
paged = get(admin, '/customers?page=1&limit=1')
check('customers come a page at a time, by name',
      paged[0] == 200 and len(paged[1]['items']) == 1 and paged[1]['pagination']['limit'] == 1
      and paged[1]['pagination']['total'] == int(sql('select count(*) from customers'))
      and paged[1]['items'][0]['displayName'] == sql('select display_name from customers order by display_name, id limit 1'),
      str(paged)[:300])
ledger = get(admin, '/customers/' + CUSTOMER)
entries = ledger[1]['entries'] if ledger[0] == 200 else []
check('the account shows each charge with the debt after it',
      ledger[0] == 200 and ledger[1]['balanceUzs'] == str(debt) and ledger[1]['openingRecorded'] is False
      and [(e['kind'], e['amountUzs'], e['balanceAfterUzs'], e['order']['id']) for e in entries]
      == [('CHARGE', str(owed), str(owed), one), ('CHARGE', str(total), str(debt), second['id'])], str(ledger)[:500])
second_page = get(admin, '/customers/%s?page=2&limit=1' % CUSTOMER)
check('a later page still counts the debt over the whole account',
      second_page[0] == 200 and [e['balanceAfterUzs'] for e in second_page[1]['entries']] == [str(debt)], str(second_page)[:300])
payments = get(admin, '/customers/%s/payments' % CUSTOMER)
check("the customer's payments, oldest first, without the guest's",
      payments[0] == 200 and [(p['orderId'], p['amountUzs'], p['method']) for p in payments[1]['items']]
      == [(one, str(BOX // 2), 'CARD'), (third['id'], str(total), 'TRANSFER')], str(payments)[:400])
desk = seen(admin.call('GET', '/api/admin/orders?search=' + first['number'][:24]))
check('the order desk shows the same paid and remaining',
      desk[0] == 200 and (desk[1]['items'][0]['paidUzs'], desk[1]['items'][0]['remainingUzs']) == (str(BOX // 2), str(owed)), str(desk)[:300])
check('refused reads: a search too long, a page of nothing, a time that is none, a customer that is nobody',
      why(get(admin, '/customers?search=' + 'x' * 161)) == 'INVALID_REQUEST' and why(get(admin, '/customers?page=0')) == 'INVALID_REQUEST'
      and why(get(admin, '/customers/%s?from=yesterday' % CUSTOMER)) == 'INVALID_REQUEST'
      and why(get(admin, '/customers/%s' % uuid.uuid4())) == 'NOT_FOUND'
      and why(get(admin, '/customers/%s/payments' % uuid.uuid4())) == 'NOT_FOUND'
      and why(get(admin, '/orders/%s?x=1' % one)) == 'INVALID_REQUEST')

# the same operation many times at once
raced = completed()
same = instructions('PARTIAL', BOX, raced['version'])
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda _: settle(admin, raced['id'], same), range(6)))
print('   one operation sent 6 times at once:', count(results))
answers = {str(r[1]) for r in results if r[0] == 200}
check('it is recorded once and every answer given is the same',
      len(answers) == 1 and all(r[0] == 200 or why(r) == 'FINANCE_BUSY' for r in results)
      and recorded(raced['id']) == 'PARTIAL %d %d | paid %d x1 | charged %d x1 | audit 1 | v%d' % (total, BOX, BOX, total - BOX, raced['version'] + 1),
      recorded(raced['id']))

# many operations for one order at once
torn = completed()
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda turn: settle(admin, torn['id'], instructions('PARTIAL', BOX + turn, torn['version'])), range(6)))
print('   6 operations for one order at once:', count(results))
kept = int(sql("select coalesce(sum(amount_uzs), 0) from order_payments where order_id = '%s'" % torn['id']))
check('exactly one is recorded',
      sum(r[0] == 200 for r in results) == 1
      and all(r[0] == 200 or why(r) in ('ORDER_STALE', 'ORDER_SETTLED', 'FINANCE_BUSY') for r in results)
      and recorded(torn['id']) == 'PARTIAL %d %d | paid %d x1 | charged %d x1 | audit 1 | v%d' % (total, kept, kept, total - kept, torn['version'] + 1),
      recorded(torn['id']))
debt += (total - BOX) + (total - kept)
check("the customer's debt is the sum of what was charged", balance(CUSTOMER) == debt
      and get(admin, '/customers/' + CUSTOMER)[1]['balanceUzs'] == str(debt), '%d %d' % (balance(CUSTOMER), debt))

# employees
clerk, _, _ = lib.employee(TAG + 'f', ['orders.read.all', 'orders.update', 'orders.issue', 'customers.lookup'])
fresh = completed()
check('an employee records no money, whatever their roles allow',
      why(settle(clerk, fresh['id'], instructions('FULL', total, fresh['version']))) == 'FORBIDDEN'
      and recorded(fresh['id']).startswith('none |'))
check('and reads none',
      all(get(clerk, path)[0] == 403 for path in ('/customers', '/customers/' + CUSTOMER, '/customers/%s/payments' % CUSTOMER,
                                                 '/orders/' + one, '/operations/' + part['operationId'])))

# the whole database
check('every settlement comes to its payment and its charge',
      sql("select count(*) from order_settlements s where s.total_uzs <> coalesce((select amount_uzs from order_payments "
          "where id = s.payment_id), 0) + coalesce((select amount_uzs from customer_ledger where id = s.charge_id), 0) "
          "or s.initial_paid_uzs <> coalesce((select amount_uzs from order_payments where id = s.payment_id), 0)") == '0'
      and sql("select count(*) from order_settlements s join orders o on o.id = s.order_id where s.total_uzs <> o.total_uzs "
              "or s.revision <> o.current_revision or o.status <> 'COMPLETED'") == '0')
check('no customer is below nothing, and no order is paid for more than it costs as its payments now count',
      sql("select count(*) from (select customer_id from customer_ledger group by customer_id having sum(amount_uzs) < 0) x") == '0'
      and sql("select count(*) from orders o where o.total_uzs < (select coalesce(sum(coalesce((select x.amount_uzs from payment_corrections x "
              "where x.payment_id = p.id order by x.revision desc limit 1), p.amount_uzs)), 0) from order_payments p where p.order_id = o.id)") == '0')
check('nothing answered with a server error', not any(status >= 500 for status in statuses), str(dict(statuses)))
errors = lib.errors_logged()
if errors is not None:
    check('nothing logged as an error by the application', errors == 0, str(errors))
print('   answers by status:', dict(sorted(statuses.items())))
print('   left in the database: 1 customer, 9 orders, 6 settlements, 1 employee and 1 role of run', TAG)
tally.finish()
