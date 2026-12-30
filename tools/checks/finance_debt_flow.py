"""Recording what customers owe through the pages of the workspace against the real API (Java +
PostgreSQL, throwaway database), in Chromium.

Makes a customer with a completed order recorded as paid in part. Then, in the browser, on the
customer's account: enters a debt from before, adjusts the debt, takes a payment towards the
order, corrects a payment and reads its corrections; has a recording refused because the account
changed behind the page; and corrects the method of a guest's payment on the order's page. The
customer, the orders and the money records it makes stay.
"""
import json
import random
import uuid

import lib
from playwright.sync_api import sync_playwright

BASE = lib.APP
sql = lib.sql
tally = lib.Tally()
check = tally.check
TAG = '%05d' % random.randrange(10 ** 5)
NAME = 'Qarz oqimi %s' % TAG
PRODUCT = sql("select id from products where sku = 'SAMPLE-A01'")
BOX = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BOX' and tier = 'WHOLESALE'" % PRODUCT))
RETAIL = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BOX' and tier = 'RETAIL'" % PRODUCT))


def money(amount):
    return '{:,}'.format(amount).replace(',', ' ')


def debt():
    return int(sql("select coalesce(sum(amount_uzs), 0) from customer_ledger where customer_id = '%s'" % CUSTOMER))


def last(column, table='customer_ledger'):
    return sql("select %s from %s where customer_id = '%s' order by created_at desc, id desc limit 1" % (column, table, CUSTOMER))


api = lib.administrator()
buyer, account = lib.customer(NAME, '93' + TAG + '%02d' % random.randrange(100))
CUSTOMER = account['customerId']
total = 2 * BOX
first = lib.complete_order(api, lib.place_order(PRODUCT, name=NAME, quantity=2, buyer=buyer)['id'])
settled = api.call('POST', '/api/admin/finance/orders/%s/settlement' % first['id'], {
    'operationId': str(uuid.uuid4()), 'confirmed': True, 'expectedVersion': first['version'], 'expectedRevision': 2,
    'mode': 'PARTIAL', 'paidUzs': str(BOX), 'method': 'CASH', 'receivedAt': '2026-01-05T09:30:00Z'})
assert settled[0] == 200, settled
owed = total - BOX
with sync_playwright() as pw:
    browser = lib.launch(pw)
    context = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
    lib.in_uzbek(context)
    page = context.new_page()
    errors = []
    sent = []
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.on('request', lambda r: r.method == 'POST' and '/api/admin/finance/' in r.url
            and sent.append((r.url.split('/api/admin/finance/')[1], json.loads(r.post_data))))
    lib.sign_in(page)
    main = page.locator('main')
    button = lambda name: main.get_by_role('button', name=name, exact=True)
    field = lambda name: main.get_by_label(name, exact=True)
    text = lambda: ' '.join(main.inner_text().replace('\xa0', ' ').split())
    fits = lambda: page.evaluate('document.documentElement.scrollWidth <= innerWidth')
    actions = main.locator('section[aria-labelledby=account-actions]')
    asked = lambda: ' '.join(main.locator('form dl').inner_text().replace('\xa0', ' ').split())

    page.goto(BASE + '/admin/finance/' + CUSTOMER)
    main.get_by_role('heading', name=NAME).wait_for()
    actions.get_by_role('button').first.wait_for()
    check('the account offers a payment, an adjustment and a debt from before',
          [b.inner_text() for b in actions.get_by_role('button').all()]
          == ['Qarz to‘lovini qabul qilish', 'Qarzni tuzatish', 'Boshlang‘ich qarzni yozish'], actions.inner_text())

    # a debt from before
    button('Boshlang‘ich qarzni yozish').click()
    button('Davom etish').click()
    check('it needs an amount', 'Summani to‘g‘ri kiriting.' in text() and button('Ha, yozilsin').count() == 0)
    field('Summa').fill('500 000')
    button('Davom etish').click()
    check('and a reason', 'Sababni bir qatorda yozing' in text() and button('Ha, yozilsin').count() == 0)
    field('Sabab').fill('Eski daftardan')
    page.screenshot(path=lib.pictures() + '/finance-opening-form-390.png', full_page=True)
    check('the form fits a phone', fits())
    button('Davom etish').click()
    check('asked before it is recorded, with what the debt will be',
          'Qarz o‘zgarishi +500 000 so‘m' in asked() and 'Qarz bo‘ladi %s so‘m' % money(owed + 500000) in asked()
          and 'Sabab Eski daftardan' in asked() and sent == [] and debt() == owed, asked())
    page.screenshot(path=lib.pictures() + '/finance-opening-asked-390.png', full_page=True)
    button('Ha, yozilsin').click()
    actions.get_by_role('status').wait_for()
    main.get_by_text('Boshlang‘ich qarz', exact=True).wait_for()
    check('recorded once, on the account as the page showed it',
          debt() == owed + 500000 and len(sent) == 1 and sent[0][0] == 'customers/%s/opening' % CUSTOMER
          and sent[0][1]['amountUzs'] == '500000' and sent[0][1]['reason'] == 'Eski daftardan'
          and sent[0][1]['confirmed'] is True and sent[0][1]['expectedVersion'] == 2, str(sent))
    check('the page shows the new debt and offers no debt from before any more',
          'Hozirgi qarz %s so‘m' % money(owed + 500000) in text() and button('Boshlang‘ich qarzni yozish').count() == 0
          and 'Yozildi.' in actions.inner_text(), text()[:300])

    # an adjustment
    button('Qarzni tuzatish').click()
    main.get_by_label('Nima qilinadi', exact=True).select_option('LESS')
    field('Summa').fill(money(owed + 500001))
    field('Sabab').fill('Kechirildi')
    button('Davom etish').click()
    check('the debt is not lowered below nothing', 'Bunda mijoz qarzi noldan kam bo‘lib qoladi.' in text() and button('Ha, yozilsin').count() == 0)
    field('Summa').fill('100 000')
    button('Davom etish').click()
    check('lowering it is asked about as such', 'Qarz o‘zgarishi −100 000 so‘m' in asked(), asked())
    button('Orqaga').click()
    check('going back keeps what was typed', field('Summa').input_value() == '100 000' and field('Sabab').input_value() == 'Kechirildi')
    button('Davom etish').click()
    button('Ha, yozilsin').click()
    actions.get_by_role('status').wait_for()
    check('the adjustment is recorded as an amount below nothing',
          debt() == owed + 400000 and last('concat(kind, amount_uzs, reason)') == 'ADJUSTMENT-100000Kechirildi'
          and sent[-1][0] == 'customers/%s/adjustments' % CUSTOMER and sent[-1][1]['expectedVersion'] == 3, str(sent[-1]))

    # a payment towards the order
    button('Qarz to‘lovini qabul qilish').click()
    order = main.get_by_label('Buyurtma (ixtiyoriy)', exact=True)
    check('the order put on the debt can be chosen', [o.inner_text() for o in order.locator('option').all()]
          == ['Buyurtmaga bog‘lanmasin', first['number']], order.inner_text())
    order.select_option(first['id'])
    main.get_by_text('Bu buyurtma bo‘yicha to‘lanmagan: %s so‘m' % money(owed)).wait_for()
    field('Summa').fill(money(owed + 1))
    button('Davom etish').click()
    check('no more than is unpaid of it is taken', 'Summa buyurtmaning to‘lanmagan qismidan katta.' in text())
    field('Summa').fill(money(owed))
    main.get_by_label('To‘lov usuli', exact=True).select_option('TRANSFER')
    field('Izoh (ixtiyoriy)').fill('Bank orqali')
    page.screenshot(path=lib.pictures() + '/finance-debt-payment-form-390.png', full_page=True)
    check('the payment form fits a phone', fits())
    button('Davom etish').click()
    check('asked with the order, the method and the debt after',
          'Olingan summa %s so‘m' % money(owed) in asked() and 'O‘tkazma' in asked() and first['number'] in asked()
          and 'Qarz bo‘ladi 400 000 so‘m' in asked(), asked())
    page.screenshot(path=lib.pictures() + '/finance-debt-payment-asked-390.png', full_page=True)
    button('Ha, yozilsin').click()
    actions.get_by_role('status').wait_for()
    payment = last('id', 'order_payments')
    check('the payment is recorded towards the order, with its note',
          debt() == 400000 and last("amount_uzs || ' ' || method || ' ' || note || ' ' || order_id", 'order_payments')
          == '%d TRANSFER Bank orqali %s' % (owed, first['id']) and sent[-1][1]['orderId'] == first['id']
          and sent[-1][1]['receivedAt'].endswith('Z'), str(sent[-1]))
    check('the order is paid for in full now',
          api.call('GET', '/api/admin/finance/orders/' + first['id'])[1]['item']['remainingUzs'] == '0')

    # a correction of that payment
    row = main.locator('section[aria-labelledby=account-payments] > ul > li').filter(has_text='O‘tkazma')
    row.wait_for()
    row.get_by_role('button', name='To‘g‘rilash', exact=True).click()
    check('the correction starts from the payment as it counts',
          row.get_by_label('Summa', exact=True).input_value() == money(owed)
          and row.get_by_label('To‘lov usuli', exact=True).input_value() == 'TRANSFER')
    row.get_by_role('button', name='Davom etish', exact=True).click()
    check('a correction that changes nothing is none', 'Hech narsa o‘zgartirilmadi.' in row.inner_text())
    row.get_by_label('Summa', exact=True).fill(money(owed - 25000))
    row.get_by_label('Sabab', exact=True).fill('Kam sanalgan')
    page.screenshot(path=lib.pictures() + '/finance-correction-form-390.png', full_page=True)
    check('the correction form fits a phone', fits())
    row.get_by_role('button', name='Davom etish', exact=True).click()
    check('asked with what it was, what it becomes and the debt after',
          'Summa %s → %s so‘m' % (money(owed), money(owed - 25000)) in asked() and 'Qarz o‘zgarishi +25 000 so‘m' in asked()
          and 'Qarz bo‘ladi 425 000 so‘m' in asked(), asked())
    page.screenshot(path=lib.pictures() + '/finance-correction-asked-390.png', full_page=True)
    row.get_by_role('button', name='Ha, yozilsin', exact=True).click()
    row.get_by_text('Tuzatishlar: 1').wait_for()
    check('the payment stays as written; the correction and an adjustment are kept',
          debt() == 425000 and sql("select p.amount_uzs || ' ' || x.revision || ' ' || x.amount_uzs || ' ' || x.reason from payment_corrections x "
                                   "join order_payments p on p.id = x.payment_id where p.id = '%s'" % payment)
          == '%d 1 %d Kam sanalgan' % (owed, owed - 25000)
          and sent[-1][0] == 'payments/%s/corrections' % payment and sent[-1][1]['expectedCorrectionRevision'] == 0, str(sent[-1]))
    row.get_by_text('Tuzatishlar: 1').click()
    check('the row shows what it counts as, how it was written and its correction',
          '%s so‘m' % money(owed - 25000) in row.inner_text().replace('\xa0', ' ')
          and 'Tuzatilgan, avval %s so‘m' % money(owed) in row.inner_text().replace('\xa0', ' ')
          and 'Kam sanalgan' in row.inner_text() and row.get_by_role('button', name='To‘g‘rilash', exact=True).count() == 1
          and row.get_by_label('Summa', exact=True).count() == 0 and 'To‘lov to‘g‘rilandi.' in row.inner_text(),
          row.inner_text())
    page.screenshot(path=lib.pictures() + '/finance-account-corrected-390.png', full_page=True)
    check('the account with its corrections fits a phone', fits())

    # the account changes behind the page
    button('Qarzni tuzatish').click()
    field('Summa').fill('1 000')
    field('Sabab').fill('Orqadan')
    button('Davom etish').click()
    version = int(sql("select finance_version from customers where id = '%s'" % CUSTOMER))
    behind = api.call('POST', '/api/admin/finance/customers/%s/adjustments' % CUSTOMER, {
        'operationId': str(uuid.uuid4()), 'confirmed': True, 'expectedVersion': version, 'amountUzs': '5000', 'reason': 'Boshqa oynadan'})
    assert behind[0] == 200, behind
    button('Ha, yozilsin').click()
    main.get_by_role('alert').wait_for()
    main.get_by_text('Hozirgi qarz').wait_for()
    check('a recording decided on an older account is refused, and the page says so and reads the account again',
          'Hisob o‘zgargan' in main.get_by_role('alert').inner_text() and debt() == 430000
          and field('Summa').input_value() == '1 000', main.get_by_role('alert').inner_text())
    main.get_by_text('430 000 so‘m').first.wait_for()
    button('Davom etish').click()
    check('asked anew, it is decided on the account as it is now', 'Qarz bo‘ladi 431 000 so‘m' in asked(), asked())
    button('Ha, yozilsin').click()
    actions.get_by_role('status').wait_for()
    check('and is recorded then', debt() == 431000 and sent[-1][1]['expectedVersion'] == version + 1
          and sent[-1][1]['operationId'] != sent[-2][1]['operationId'], str(sent[-1]))
    check('no error on the pages', errors == [], str(errors))

    # a guest's payment, on the order's page
    walk_in = lib.complete_order(api, lib.place_order(PRODUCT, name='Mehmon ' + TAG, quantity=1)['id'])
    paid = api.call('POST', '/api/admin/finance/orders/%s/settlement' % walk_in['id'], {
        'operationId': str(uuid.uuid4()), 'confirmed': True, 'expectedVersion': walk_in['version'], 'expectedRevision': 2,
        'mode': 'FULL', 'paidUzs': str(RETAIL), 'method': 'CASH', 'receivedAt': '2026-01-05T09:30:00Z'})
    assert paid[0] == 200, paid
    page.goto(BASE + '/admin/orders/' + walk_in['id'])
    card = main.locator('section[aria-labelledby=order-payment]')
    card.get_by_role('button', name='To‘g‘rilash', exact=True).click()
    check("a guest's payment keeps its amount", card.get_by_label('Summa', exact=True).is_disabled()
          and 'Mehmon to‘lovining summasi o‘zgartirilmaydi' in card.inner_text())
    card.get_by_label('To‘lov usuli', exact=True).select_option('CARD')
    card.get_by_label('Sabab', exact=True).fill('Karta edi')
    page.screenshot(path=lib.pictures() + '/finance-guest-correction-form-390.png', full_page=True)
    check("the guest's correction fits a phone", fits())
    card.get_by_role('button', name='Davom etish', exact=True).click()
    card.get_by_role('button', name='Ha, yozilsin', exact=True).click()
    card.get_by_text('Tuzatishlar: 1').wait_for()
    check('its method is corrected on the version of the order, with no movement',
          sql("select x.method || ' ' || x.amount_uzs || ' ' || (x.adjustment_id is null) from payment_corrections x join order_payments p "
              "on p.id = x.payment_id where p.order_id = '%s'" % walk_in['id']) == 'CARD %d true' % RETAIL
          and sent[-1][1]['expectedVersion'] == walk_in['version'] + 1 and 'Karta' in card.inner_text(), str(sent[-1]))
    check('no error on the order page', errors == [], str(errors))
    context.close()

    # wide, in the dark theme, in Russian
    context = browser.new_context(viewport={'width': 1280, 'height': 800}, storage_state=lib.signed_in_state(browser))
    lib.in_uzbek(context, theme='dark', lang='ru')
    page = context.new_page()
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.goto(BASE + '/admin/finance/' + CUSTOMER)
    main = page.locator('main')
    main.get_by_role('heading', name=NAME).wait_for()
    main.get_by_role('button', name='Принять оплату долга', exact=True).click()
    main.get_by_label('Сумма', exact=True).fill('1 000')
    main.get_by_role('button', name='Продолжить', exact=True).click()
    main.get_by_role('button', name='Да, записать', exact=True).wait_for()
    page.screenshot(path=lib.pictures() + '/finance-debt-payment-asked-1280-dark-ru.png', full_page=True)
    check('the question is shown wide, dark and in Russian', 'Долг станет' in main.inner_text()
          and 'После сохранения запись не удаляется' in main.inner_text(), main.inner_text()[:300])
    check('no error on the later pages', errors == [], str(errors))
    browser.close()

logged = lib.errors_logged()
if logged is not None:
    check('nothing logged as an error by the application', logged == 0, str(logged))
print('   left in the database: 1 customer, 2 orders and their money records of run', TAG)
tally.finish()
