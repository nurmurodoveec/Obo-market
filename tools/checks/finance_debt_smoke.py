"""What customers owe beyond the settlement of an order, over real HTTP on the packaged application
(throwaway database).

Makes customers, records a debt from before, adjustments and payments of the debt, some of them
towards a recorded order, and corrects payments, a guest's among them; sends the same operation
again and many times at once, and many operations for one account at once. Then reads the money
back the way the finance screens do. The customers, the orders, the money records and the employee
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
PRODUCT = sql("select id from products where sku = 'SAMPLE-A01'")
BOX = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BOX' and tier = 'WHOLESALE'" % PRODUCT))
RETAIL = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BOX' and tier = 'RETAIL'" % PRODUCT))
statuses = collections.Counter()


def count(results):
    return dict(collections.Counter('%d %s' % (r[0], why(r)) for r in results))


def moment(seconds=-60):
    at = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(seconds=seconds)
    return at.strftime('%Y-%m-%dT%H:%M:%SZ')


def post(client, path, body):
    result = client.call('POST', FINANCE + path, body)
    statuses[result[0]] += 1
    return result


def get(client, path):
    result = client.call('GET', FINANCE + path)
    statuses[result[0]] += 1
    return result


def about(version, **rest):
    return {'operationId': str(uuid.uuid4()), 'confirmed': True, 'expectedVersion': version, **rest}


def movement(version, amount, reason='Sinov'):
    return about(version, amountUzs=str(amount), reason=reason)


def paying(version, amount, method='CASH', at=None, **rest):
    return about(version, amountUzs=str(amount), method=method, receivedAt=at or moment(), **rest)


def correcting(version, revision, amount, method='CASH', at=None, reason='Tuzatish'):
    return about(version, expectedCorrectionRevision=revision, amountUzs=str(amount), method=method,
                 receivedAt=at or moment(), reason=reason)


def kept(customer):
    """The debt, the movements, the payments, the corrections and the audit rows of a customer,
    then the version of the account."""
    return sql(
        "select (select coalesce(sum(amount_uzs), 0) from customer_ledger where customer_id = c.id) || ' x' || "
        "(select count(*) from customer_ledger where customer_id = c.id) || ' | payments ' || "
        "(select count(*) from order_payments where customer_id = c.id) || ' | corrections ' || "
        "(select count(*) from payment_corrections x join order_payments p on p.id = x.payment_id where p.customer_id = c.id) || "
        "' | audit ' || (select count(*) from audit_log where action like 'FINANCE\\_%%' and "
        "(entity_id = c.id::text or entity_id in (select id::text from order_payments where customer_id = c.id))) || "
        "' | v' || c.finance_version from customers c where c.id = '%s'" % customer)


def version(customer):
    return int(sql("select finance_version from customers where id = '%s'" % customer))


def order_version(order):
    return int(sql("select version from orders where id = '%s'" % order))


admin = lib.administrator()
NAME = 'Qarz sinovi %s' % TAG
buyer, account = lib.customer(NAME, '96' + TAG + '%02d' % random.randrange(100))
CUSTOMER = account['customerId']
ACCOUNT = '/customers/' + CUSTOMER
total = 2 * BOX
untouched = '0 x0 | payments 0 | corrections 0 | audit 0 | v1'
check('a new customer owes nothing and has an account at its first version', kept(CUSTOMER) == untouched, kept(CUSTOMER))

# a debt from before these records: what is refused
good = movement(1, 500000, '  Eski daftardan  ')
for name, change in (('no confirmation', {'confirmed': False}), ('an amount as a number', {'amountUzs': 500000}),
                     ('an amount below nothing', {'amountUzs': '-500000'}), ('an amount of nothing', {'amountUzs': '0'}),
                     ('no reason', {'reason': None}), ('a reason of spaces', {'reason': '   '}),
                     ('a reason of two lines', {'reason': 'bir\nikki'}), ('a reason too long', {'reason': 'x' * 2001}),
                     ('an unknown field', {'orderId': str(uuid.uuid4())}), ('an operation that is no id', {'operationId': 'x'}),
                     ('version zero', {'expectedVersion': 0})):
    check('opening refused: ' + name, why(post(admin, ACCOUNT + '/opening', {**good, **change})) == 'INVALID_REQUEST')
stale = post(admin, ACCOUNT + '/opening', {**good, 'expectedVersion': 2})
check('refused: decided on another version of the account', stale[0] == 409 and why(stale) == 'FINANCE_STALE', str(stale))
check('refused: a customer that is nobody, or an id that is none',
      why(post(admin, '/customers/%s/opening' % uuid.uuid4(), good)) == 'NOT_FOUND'
      and why(post(admin, '/customers/x/opening', good)) == 'INVALID_REQUEST'
      and why(post(admin, ACCOUNT + '/opening?x=1', good)) == 'INVALID_REQUEST')
guest = lib.Api()
tokenless = lib.Api()
tokenless.cookies = dict(admin.cookies)
clerk, _, _ = lib.employee(TAG + 'd', ['orders.read.all', 'orders.update', 'orders.issue', 'customers.lookup'])
writes = {ACCOUNT + '/opening': good, ACCOUNT + '/adjustments': movement(1, 5),
          ACCOUNT + '/payments': paying(1, 5), '/payments/%s/corrections' % uuid.uuid4(): correcting(1, 0, 5)}
check('refused: nobody signed in, the customer, an employee, and nothing without the CSRF token',
      all(post(guest, path, body)[0] in (401, 403) and why(post(buyer, path, body)) == 'FORBIDDEN'
          and why(post(clerk, path, body)) == 'FORBIDDEN' and why(post(tokenless, path, body)) == 'CSRF_INVALID'
          for path, body in writes.items()))
check('none of these was recorded, and no operation of them is remembered',
      kept(CUSTOMER) == untouched and why(get(admin, '/operations/' + good['operationId'])) == 'NOT_FOUND', kept(CUSTOMER))

# recorded
done = post(admin, ACCOUNT + '/opening', good)
check('a debt from before: a receipt naming the operation and the customer',
      done == (200, {'operationId': good['operationId'], 'kind': 'OPENING', 'customerId': CUSTOMER, 'orderId': None,
                     'paymentId': None, 'correctionId': None}), str(done))
check('a movement and an audit row; the account has its next version',
      kept(CUSTOMER) == '500000 x1 | payments 0 | corrections 0 | audit 1 | v2'
      and sql("select kind || ' ' || reason from customer_ledger where customer_id = '%s'" % CUSTOMER) == 'OPENING Eski daftardan'
      and sql("select action || ' ' || entity_type || ' ' || (before->>'balanceUzs') || ' ' || (after->>'balanceUzs') || ' ' || reason "
              "from audit_log where request_id = '%s'" % good['operationId']) == 'FINANCE_OPENING Customer 0 500000 Eski daftardan',
      kept(CUSTOMER))
again = post(admin, ACCOUNT + '/opening', good)
check('the same operation again is answered as the first time and records nothing more',
      again == done and kept(CUSTOMER).endswith('audit 1 | v2'), str(again) + kept(CUSTOMER))
other = post(admin, ACCOUNT + '/opening', {**good, 'amountUzs': '500001'})
check('the same operation with other instructions', other[0] == 409 and why(other) == 'IDEMPOTENCY_CONFLICT', str(other))
check('the operation is read back by its id', get(admin, '/operations/' + good['operationId']) == done)
twice = post(admin, ACCOUNT + '/opening', movement(2, 1))
check('a debt from before is entered once', twice[0] == 409 and why(twice) == 'OPENING_EXISTS', str(twice))
read = get(admin, ACCOUNT)
check('the account says so, with the debt and the movement',
      read[0] == 200 and read[1]['openingRecorded'] is True and read[1]['balanceUzs'] == '500000'
      and read[1]['customer']['version'] == 2
      and [(e['kind'], e['amountUzs'], e['balanceAfterUzs'], e['reason']) for e in read[1]['entries']]
      == [('OPENING', '500000', '500000', 'Eski daftardan')], str(read)[:400])

# adjustments
up = post(admin, ACCOUNT + '/adjustments', movement(2, 20000, 'Yetkazish haqi'))
down = post(admin, ACCOUNT + '/adjustments', movement(3, -120000, 'Kechirildi'))
check('an adjustment raises the debt, another lowers it',
      up[0] == 200 and up[1]['kind'] == 'ADJUSTMENT' and down[0] == 200
      and kept(CUSTOMER) == '400000 x3 | payments 0 | corrections 0 | audit 3 | v4', str(up) + str(down) + kept(CUSTOMER))
below = post(admin, ACCOUNT + '/adjustments', movement(4, -400001))
check('but not below nothing', below[0] == 409 and why(below) == 'OVERPAYMENT', str(below))
check('nor past what can be kept, nor by nothing, nor on an older version',
      why(post(admin, ACCOUNT + '/adjustments', movement(4, 9223372036854775807))) == 'MONEY_OVERFLOW'
      and why(post(admin, ACCOUNT + '/adjustments', movement(4, 0))) == 'INVALID_REQUEST'
      and why(post(admin, ACCOUNT + '/adjustments', movement(3, 5))) == 'FINANCE_STALE'
      and kept(CUSTOMER).endswith('audit 3 | v4'), kept(CUSTOMER))

# a payment of the debt
for name, change in (('an amount of nothing', {'amountUzs': '0'}), ('an unknown method', {'method': 'CHEQUE'}),
                     ('a time with an offset', {'receivedAt': '2026-01-05T09:30:00+05:00'}), ('no time', {'receivedAt': None}),
                     ('a reason that is null', {'reason': None}), ('an order that is no id', {'orderId': 'x'})):
    check('payment refused: ' + name, why(post(admin, ACCOUNT + '/payments', {**paying(4, 1000), **change})) == 'INVALID_REQUEST')
late = post(admin, ACCOUNT + '/payments', paying(4, 1000, at=moment(600)))
check('refused: money received in the future', late[0] == 400 and why(late) == 'INVALID_PAYMENT_TIME', str(late))
much = post(admin, ACCOUNT + '/payments', paying(4, 400001))
check('refused: more than is owed', much[0] == 409 and why(much) == 'OVERPAYMENT', str(much))
pay = paying(4, 150000, method='TRANSFER', reason=' Bank orqali ')
paid = post(admin, ACCOUNT + '/payments', pay)
loose = sql("select id from order_payments where operation_id = '%s'" % pay['operationId'])
check('a payment of the debt: a receipt naming the payment, and no order',
      paid == (200, {'operationId': pay['operationId'], 'kind': 'PAYMENT', 'customerId': CUSTOMER, 'orderId': None,
                     'paymentId': loose, 'correctionId': None}), str(paid))
check('a payment with its note, a movement lowering the debt, and an audit row',
      kept(CUSTOMER) == '250000 x4 | payments 1 | corrections 0 | audit 4 | v5'
      and sql("select amount_uzs || ' ' || method || ' ' || note || ' ' || (order_id is null) from order_payments where id = '%s'" % loose)
      == '150000 TRANSFER Bank orqali true'
      and sql("select kind || ' ' || amount_uzs || ' ' || reason from customer_ledger where payment_id = '%s'" % loose)
      == 'PAYMENT -150000 Bank orqali', kept(CUSTOMER))

# towards an order
first = lib.complete_order(admin, lib.place_order(PRODUCT, name=NAME, quantity=2, buyer=buyer)['id'])
one = first['id']
settled = post(admin, '/orders/%s/settlement' % one, about(first['version'], expectedRevision=2, mode='PARTIAL',
                                                           paidUzs=str(BOX // 2), method='CASH', receivedAt=moment()))
assert settled[0] == 200, settled
owed = total - BOX // 2
debt = 250000 + owed
V = version(CUSTOMER)
unrecorded = lib.complete_order(admin, lib.place_order(PRODUCT, name=NAME, quantity=1, buyer=buyer)['id'])['id']
other_buyer, other_account = lib.customer('Qarz sinovi boshqa %s' % TAG, '96' + TAG + '%02d' % random.randrange(100))
theirs = lib.complete_order(admin, lib.place_order(PRODUCT, name=NAME, quantity=1, buyer=other_buyer)['id'])
assert post(admin, '/orders/%s/settlement' % theirs['id'], about(theirs['version'], expectedRevision=2, mode='CREDIT',
                                                                 paidUzs='0', method=None, receivedAt=None))[0] == 200
walk_in = lib.complete_order(admin, lib.place_order(PRODUCT, name='Mehmon ' + TAG, quantity=1)['id'])
assert post(admin, '/orders/%s/settlement' % walk_in['id'], about(walk_in['version'], expectedRevision=2, mode='FULL',
                                                                  paidUzs=str(RETAIL), method='CASH', receivedAt=moment()))[0] == 200
check('a payment counts only towards a recorded order of this customer',
      all(why(post(admin, ACCOUNT + '/payments', paying(V, 1000, orderId=order))) == 'PAYMENT_ORDER_INVALID'
          for order in (unrecorded, theirs['id'], walk_in['id']))
      and why(post(admin, ACCOUNT + '/payments', paying(V, 1000, orderId=str(uuid.uuid4())))) == 'NOT_FOUND')
over = post(admin, ACCOUNT + '/payments', paying(V, owed + 1, orderId=one))
check('and is no more than is unpaid of it', over[0] == 409 and why(over) == 'OVERPAYMENT' and version(CUSTOMER) == V, str(over))
towards = paying(V, 100000, method='CARD', orderId=one)
counted = post(admin, ACCOUNT + '/payments', towards)
tied = sql("select id from order_payments where operation_id = '%s'" % towards['operationId'])
debt -= 100000
check('a payment towards an order names it, and the order has its next version',
      counted == (200, {'operationId': towards['operationId'], 'kind': 'PAYMENT', 'customerId': CUSTOMER, 'orderId': one,
                        'paymentId': tied, 'correctionId': None})
      and order_version(one) == first['version'] + 2 and version(CUSTOMER) == V + 1, str(counted))
money = get(admin, '/orders/' + one)[1]['item']
check('the order shows both payments and what remains',
      money['paidUzs'] == str(BOX // 2 + 100000) and money['remainingUzs'] == str(owed - 100000)
      and [(p['amountUzs'], p['method']) for p in money['payments']] == [(str(BOX // 2), 'CASH'), ('100000', 'CARD')]
      and money['customerVersion'] == V + 1, str(money)[:400])

# corrections
first_payment = money['payments'][0]['id']
V = version(CUSTOMER)
for name, change in (('no revision', {'expectedCorrectionRevision': None}), ('a revision below nothing', {'expectedCorrectionRevision': -1}),
                     ('an amount below nothing', {'amountUzs': '-1'}), ('no reason', {'reason': ''}),
                     ('an unknown field', {'orderId': one})):
    check('correction refused: ' + name,
          why(post(admin, '/payments/%s/corrections' % first_payment, {**correcting(V, 0, 1), **change})) == 'INVALID_REQUEST')
check('refused: a payment that is none, an older account, a correction that was not the last, a time to come',
      why(post(admin, '/payments/%s/corrections' % uuid.uuid4(), correcting(V, 0, 1))) == 'NOT_FOUND'
      and why(post(admin, '/payments/%s/corrections' % first_payment, correcting(V - 1, 0, 1))) == 'FINANCE_STALE'
      and why(post(admin, '/payments/%s/corrections' % first_payment, correcting(V, 1, 1))) == 'FINANCE_STALE'
      and why(post(admin, '/payments/%s/corrections' % first_payment, correcting(V, 0, 1, at=moment(600)))) == 'INVALID_PAYMENT_TIME')
same_time = sql("select to_char(received_at at time zone 'UTC', 'YYYY-MM-DD\"T\"HH24:MI:SS.MS\"Z\"') from order_payments where id = '%s'" % first_payment)
same = post(admin, '/payments/%s/corrections' % first_payment, correcting(V, 0, BOX // 2, at=same_time))
check('refused: a correction that changes nothing', same[0] == 409 and why(same) == 'PAYMENT_UNCHANGED', str(same))
too_much = post(admin, '/payments/%s/corrections' % first_payment, correcting(V, 0, total - 100000 + 1))
check('refused: an order paid for more than it costs', too_much[0] == 409 and why(too_much) == 'OVERPAYMENT', str(too_much))
before = kept(CUSTOMER)
less = correcting(V, 0, BOX // 2 - 30000, method='TRANSFER', reason=' Kam sanalgan ')
fixed = post(admin, '/payments/%s/corrections' % first_payment, less)
correction = sql("select id from payment_corrections where payment_id = '%s'" % first_payment)
debt += 30000
check('a correction to less: a receipt naming the payment, the order and the correction',
      fixed == (200, {'operationId': less['operationId'], 'kind': 'PAYMENT_CORRECTION', 'customerId': CUSTOMER, 'orderId': one,
                      'paymentId': first_payment, 'correctionId': correction}), str(fixed))
check('the payment stays as written; a correction and an adjustment of the difference are kept',
      sql("select p.amount_uzs || ' ' || p.method || ' | ' || x.revision || ' ' || x.amount_uzs || ' ' || x.method || ' ' || x.reason || ' | ' || "
          "l.kind || ' ' || l.amount_uzs || ' ' || (l.order_id = p.order_id) from payment_corrections x join order_payments p on p.id = x.payment_id "
          "join customer_ledger l on l.id = x.adjustment_id where x.id = '%s'" % correction)
      == '%d CASH | 1 %d TRANSFER Kam sanalgan | ADJUSTMENT 30000 true' % (BOX // 2, BOX // 2 - 30000)
      and int(kept(CUSTOMER).split(' ')[0]) == debt and version(CUSTOMER) == V + 1 and order_version(one) == first['version'] + 3,
      before + ' -> ' + kept(CUSTOMER))
money = get(admin, '/orders/' + one)[1]['item']
shown = money['payments'][0]
check('read back: what the payment counts as, how it was written, and its correction',
      money['paidUzs'] == str(BOX // 2 - 30000 + 100000) and shown['amountUzs'] == str(BOX // 2)
      and shown['effectiveAmountUzs'] == str(BOX // 2 - 30000) and shown['method'] == 'TRANSFER' and shown['correctionRevision'] == 1
      and [(c['revision'], c['amountUzs'], c['reason'], c['actor']['label']) for c in shown['corrections']]
      == [(1, str(BOX // 2 - 30000), 'Kam sanalgan', lib.ADMIN_LOGIN)], str(money)[:500])
desk = admin.call('GET', '/api/admin/orders?search=' + first['number'][:24])
statuses[desk[0]] += 1
check('the order desk shows the same paid and remaining after the correction',
      desk[0] == 200 and (desk[1]['items'][0]['paidUzs'], desk[1]['items'][0]['remainingUzs'])
      == (money['paidUzs'], money['remainingUzs']), str(desk)[:300])
V = version(CUSTOMER)
method_only = post(admin, '/payments/%s/corrections' % first_payment, correcting(V, 1, BOX // 2 - 30000, method='CARD', at=same_time))
check('a correction of the method alone moves no debt but is a correction',
      method_only[0] == 200 and int(kept(CUSTOMER).split(' ')[0]) == debt
      and sql("select count(*) || ' ' || count(adjustment_id) from payment_corrections where payment_id = '%s'" % first_payment) == '2 1'
      and version(CUSTOMER) == V + 1, str(method_only) + kept(CUSTOMER))
V = version(CUSTOMER)
back = post(admin, '/payments/%s/corrections' % loose, correcting(V, 0, 0, method='TRANSFER', reason='Pul qaytarildi'))
debt += 150000
check('a payment of a debt can be taken back whole',
      back[0] == 200 and back[1]['orderId'] is None and int(kept(CUSTOMER).split(' ')[0]) == debt
      and get(admin, ACCOUNT + '/payments')[1]['items'][0]['effectiveAmountUzs'] == '0', str(back) + kept(CUSTOMER))

# a guest's payment
G = order_version(walk_in['id'])
guest_payment = sql("select id from order_payments where order_id = '%s'" % walk_in['id'])
check("a guest's payment keeps its amount, and is corrected on the version of the order",
      why(post(admin, '/payments/%s/corrections' % guest_payment, correcting(G, 0, RETAIL - 1))) == 'GUEST_PAYMENT_CORRECTION_UNSUPPORTED'
      and why(post(admin, '/payments/%s/corrections' % guest_payment, correcting(G + 1, 0, RETAIL, method='CARD'))) == 'FINANCE_STALE')
by_card = post(admin, '/payments/%s/corrections' % guest_payment, correcting(G, 0, RETAIL, method='CARD'))
check('its method is corrected, with no customer and no movement',
      by_card[0] == 200 and by_card[1]['customerId'] is None and by_card[1]['orderId'] == walk_in['id']
      and order_version(walk_in['id']) == G + 1
      and sql("select count(*) from payment_corrections where payment_id = '%s' and adjustment_id is null" % guest_payment) == '1',
      str(by_card))

# the account, as the finance screen reads it
read = get(admin, ACCOUNT)
check('the account shows every movement with the debt after it',
      read[0] == 200 and read[1]['balanceUzs'] == str(debt)
      and [e['kind'] for e in read[1]['entries']] == ['OPENING', 'ADJUSTMENT', 'ADJUSTMENT', 'PAYMENT', 'CHARGE', 'PAYMENT', 'ADJUSTMENT', 'ADJUSTMENT']
      and read[1]['entries'][-1]['balanceAfterUzs'] == str(debt)
      and read[1]['entries'][5]['order']['id'] == one, str(read)[:600])

# the same operation many times at once
V = version(CUSTOMER)
same = movement(V, 7000, 'Poyga')
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda _: post(admin, ACCOUNT + '/adjustments', same), range(6)))
print('   one adjustment sent 6 times at once:', count(results))
debt += 7000
check('it is recorded once and every answer given is the same',
      len({str(r[1]) for r in results if r[0] == 200}) == 1 and all(r[0] == 200 or why(r) == 'FINANCE_BUSY' for r in results)
      and int(kept(CUSTOMER).split(' ')[0]) == debt and version(CUSTOMER) == V + 1, kept(CUSTOMER))

# many payments for one account at once, each more than half of what is owed
V = version(CUSTOMER)
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda turn: post(admin, ACCOUNT + '/payments', paying(V, debt // 2 + 1 + turn)), range(6)))
print('   6 payments of one debt at once:', count(results))
taken = debt - int(kept(CUSTOMER).split(' ')[0])
check('exactly one is taken, and the customer never owes less than nothing',
      sum(r[0] == 200 for r in results) == 1 and all(r[0] == 200 or why(r) in ('FINANCE_STALE', 'FINANCE_BUSY') for r in results)
      and debt // 2 < taken <= debt // 2 + 6 and version(CUSTOMER) == V + 1, '%d %s' % (taken, kept(CUSTOMER)))
debt -= taken

# many corrections of one payment at once
V = version(CUSTOMER)
with cf.ThreadPoolExecutor(6) as pool:
    results = list(pool.map(lambda turn: post(admin, '/payments/%s/corrections' % tied, correcting(V, 0, 90000 + turn)), range(6)))
print('   6 corrections of one payment at once:', count(results))
check('exactly one correction is kept',
      sum(r[0] == 200 for r in results) == 1 and all(r[0] == 200 or why(r) in ('FINANCE_STALE', 'FINANCE_BUSY') for r in results)
      and sql("select count(*) from payment_corrections where payment_id = '%s'" % tied) == '1', str(count(results)))

# the whole database
check('no customer is below nothing, and no order is paid for more than it costs as its payments now count',
      sql("select count(*) from (select customer_id from customer_ledger group by customer_id having sum(amount_uzs) < 0) x") == '0'
      and sql("select count(*) from orders o where o.total_uzs < (select coalesce(sum(coalesce((select x.amount_uzs from payment_corrections x "
              "where x.payment_id = p.id order by x.revision desc limit 1), p.amount_uzs)), 0) from order_payments p where p.order_id = o.id)") == '0')
check('every payment of a debt has its movement, and every correction of an amount its adjustment',
      sql("select count(*) from customer_ledger l join order_payments p on p.id = l.payment_id where l.kind = 'PAYMENT' and l.amount_uzs <> -p.amount_uzs") == '0'
      and sql("select count(*) from payment_corrections x join order_payments p on p.id = x.payment_id left join customer_ledger l on l.id = x.adjustment_id "
              "where coalesce(l.amount_uzs, 0) <> coalesce((select y.amount_uzs from payment_corrections y where y.payment_id = x.payment_id "
              "and y.revision = x.revision - 1), p.amount_uzs) - x.amount_uzs") == '0')
check('every account has one version more than it has recordings',
      sql("select finance_version - 1 from customers where id = '%s'" % CUSTOMER)
      == sql("select count(distinct request_id) from audit_log where (action like 'FINANCE\\_%%' or action = 'ORDER_SETTLED') and "
             "(entity_id = '%s' or entity_id in (select id::text from order_payments where customer_id = '%s') "
             "or entity_id in (select id::text from orders where customer_id = '%s'))" % (CUSTOMER, CUSTOMER, CUSTOMER)))
check('nothing answered with a server error', not any(status >= 500 for status in statuses), str(dict(statuses)))
errors = lib.errors_logged()
if errors is not None:
    check('nothing logged as an error by the application', errors == 0, str(errors))
print('   answers by status:', dict(sorted(statuses.items())))
print('   left in the database: 2 customers, 4 orders, their money records, 1 employee and 1 role of run', TAG)
tally.finish()
