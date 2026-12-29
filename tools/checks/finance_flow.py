"""Recording money through the pages of the workspace against the real API (Java + PostgreSQL, throwaway database), in Chromium.

Makes a customer, places orders as that customer and as a guest and completes them as the
administrator. Then, in the browser, records one order as paid in part, follows the debt to the
customer's account and to the list of customers, records a guest's order in full, and has a
settlement refused because someone else recorded the order first. The customer, the orders, the
money records and the employee it makes stay.
"""
import datetime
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
NAME = 'Moliya oqimi %s' % TAG
PRODUCT = sql("select id from products where sku = 'SAMPLE-A01'")
BOX = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BOX' and tier = 'WHOLESALE'" % PRODUCT))
RETAIL = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BOX' and tier = 'RETAIL'" % PRODUCT))


def recorded(order):
    return sql(
        "select coalesce((select mode || ' ' || total_uzs || ' ' || initial_paid_uzs from order_settlements "
        "where order_id = o.id), 'none') || ' | paid ' || (select coalesce(sum(amount_uzs), 0) from order_payments "
        "where order_id = o.id) || ' | charged ' || (select coalesce(sum(amount_uzs), 0) from customer_ledger "
        "where order_id = o.id) from orders o where o.id = '%s'" % order)


def money(amount):
    return '{:,}'.format(amount).replace(',', ' ')


api = lib.administrator()
buyer, account = lib.customer(NAME, '95' + TAG + '%02d' % random.randrange(100))
CUSTOMER = account['customerId']
total = 2 * BOX


def completed(by=buyer, name=NAME):
    return lib.complete_order(api, lib.place_order(PRODUCT, name=name, quantity=2, buyer=by)['id'])


open_order = lib.place_order(PRODUCT, name=NAME, buyer=buyer)['id']
first = completed()
one = first['id']
with sync_playwright() as pw:
    browser = lib.launch(pw)
    context = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
    lib.in_uzbek(context)
    page = context.new_page()
    errors = []
    sent = []
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.on('request', lambda r: r.method == 'POST' and '/settlement' in r.url and sent.append(json.loads(r.post_data)))
    lib.sign_in(page)
    main = page.locator('main')
    button = lambda name: main.get_by_role('button', name=name, exact=True)
    card = main.locator('section[aria-labelledby=order-payment]')
    figures = lambda: [' '.join(f.inner_text().replace('\xa0', ' ').split()) for f in card.locator('dl').first.locator('div').all()]
    fits = lambda: page.evaluate('document.documentElement.scrollWidth <= innerWidth')

    # an order that is not completed yet
    page.goto(BASE + '/admin/orders/' + open_order)
    card.get_by_text('Hisob-kitob buyurtma yakunlangach yoziladi.').wait_for()
    check('an open order shows what it costs and offers no settlement',
          figures() == ['Jami %s so‘m' % money(BOX), 'To‘landi 0 so‘m', 'Qoldi %s so‘m' % money(BOX)]
          and button('Davom etish').count() == 0, str(figures()))

    # a completed order, paid in part
    page.goto(BASE + '/admin/orders/' + one)
    card.get_by_text('Hisob-kitob hali yozilmagan.').wait_for()
    check('a completed order offers to record its payment, in full unless told otherwise',
          figures() == ['Jami %s so‘m' % money(total), 'To‘landi 0 so‘m', 'Qoldi %s so‘m' % money(total)]
          and page.input_value('#settle-mode') == 'FULL' and page.locator('#settle-paid').count() == 0
          and page.input_value('#settle-method') == 'CASH' and page.input_value('#settle-time') != '', str(figures()))
    page.select_option('#settle-mode', 'PARTIAL')
    button('Davom etish').click()
    check('a part payment needs its amount', 'Summa noldan katta va buyurtma summasidan kichik bo‘lsin.' in card.inner_text()
          and button('Ha, yozilsin').count() == 0)
    page.fill('#settle-paid', money(total))
    button('Davom etish').click()
    check('which is less than the order costs', 'Summa noldan katta' in card.inner_text() and button('Ha, yozilsin').count() == 0)
    page.fill('#settle-paid', money(BOX))
    page.select_option('#settle-method', 'CARD')
    page.screenshot(path=lib.pictures() + '/finance-settlement-form-390.png', full_page=True)
    check('the form fits a phone', fits())
    button('Davom etish').click()
    review = ' '.join(card.locator('form dl').inner_text().replace('\xa0', ' ').split())
    check('asked before it is recorded, with what will be kept',
          'Qisman to‘landi' in review and 'Olingan summa %s so‘m' % money(BOX) in review
          and 'Qarzga yoziladi %s so‘m' % money(total - BOX) in review and 'Karta' in review and sent == [], review)
    page.screenshot(path=lib.pictures() + '/finance-settlement-asked-390.png', full_page=True)
    check('nothing is recorded until it is confirmed', recorded(one) == 'none | paid 0 | charged 0', recorded(one))
    button('Orqaga').click()
    check('going back keeps what was typed', page.input_value('#settle-paid') == money(BOX) and page.input_value('#settle-method') == 'CARD')
    button('Davom etish').click()
    button('Ha, yozilsin').click()
    card.get_by_text('Qisman to‘langan, qolgani qarzga yozilgan').wait_for()
    check('recorded: a payment, the rest charged to the customer',
          recorded(one) == 'PARTIAL %d %d | paid %d | charged %d' % (total, BOX, BOX, total - BOX), recorded(one))
    check('one request, decided on the order as the page showed it',
          len(sent) == 1 and sent[0]['mode'] == 'PARTIAL' and sent[0]['paidUzs'] == str(BOX) and sent[0]['method'] == 'CARD'
          and sent[0]['confirmed'] is True and sent[0]['expectedVersion'] == first['version']
          and sent[0]['expectedRevision'] == 2 and sent[0]['receivedAt'].endswith('Z'), str(sent))
    check('the page shows it recorded and offers nothing more',
          figures() == ['Jami %s so‘m' % money(total), 'To‘landi %s so‘m' % money(BOX), 'Qoldi %s so‘m' % money(total - BOX)]
          and button('Davom etish').count() == 0 and 'Karta' in card.get_by_role('list').inner_text()
          and main.get_by_role('alert').count() == 0, str(figures()))
    page.screenshot(path=lib.pictures() + '/finance-order-settled-390.png', full_page=True)
    check('and fits a phone', fits())
    page.reload()
    card.get_by_text('Qisman to‘langan, qolgani qarzga yozilgan').wait_for()
    check('it is still so after a reload', 'To‘landi %s so‘m' % money(BOX) in figures())

    # the debt, on the customer's account
    card.get_by_role('link', name='Mijoz hisobini ochish').click()
    page.wait_for_url(BASE + '/admin/finance/' + CUSTOMER)
    main.get_by_role('heading', name=NAME).wait_for()
    text = lambda: ' '.join(main.inner_text().replace('\xa0', ' ').split())
    main.get_by_text('Karta').wait_for()
    check("the customer's account shows the debt, the charge and the payment",
          'Hozirgi qarz %s so‘m' % money(total - BOX) in text() and 'Buyurtma qarzga yozildi +%s so‘m' % money(total - BOX) in text()
          and 'Qarz: %s so‘m' % money(total - BOX) in text() and 'Karta %s so‘m' % money(BOX) in text(), text()[:600])
    page.screenshot(path=lib.pictures() + '/finance-account-390.png', full_page=True)
    check('the account fits a phone', fits())
    main.locator('section[aria-labelledby=account-entries]').get_by_role('link', name='Buyurtmani ochish').click()
    page.wait_for_url(BASE + '/admin/orders/' + one)
    check('a movement leads to its order', True)

    # the list of customers
    page.goto(BASE + '/admin')
    page.get_by_role('link', name='Moliya', exact=True).first.click()
    page.wait_for_url(BASE + '/admin/finance')
    main.locator('ul li a').first.wait_for()
    page.fill('#finance-search', TAG)
    page.keyboard.press('Enter')
    page.wait_for_url(BASE + '/admin/finance?q=' + TAG)
    main.get_by_text('Mijozlar: 1', exact=True).wait_for()
    row = ' '.join(main.locator('ul li').first.inner_text().replace('\xa0', ' ').split())
    check('the customer is found by name, with what they owe', NAME in row and '%s so‘m' % money(total - BOX) in row, row)
    page.screenshot(path=lib.pictures() + '/finance-customers-390.png', full_page=True)
    check('the list fits a phone', fits())
    main.locator('ul li a').first.click()
    page.wait_for_url(BASE + '/admin/finance/' + CUSTOMER)
    page.go_back()
    main.get_by_text('Mijozlar: 1', exact=True).wait_for()
    check('the search survives going to an account and back', page.input_value('#finance-search') == TAG)
    page.fill('#finance-search', 'zzzzzz' + TAG)
    page.keyboard.press('Enter')
    main.get_by_text('Bunday mijoz topilmadi.').wait_for()
    check('a search that finds nobody says so', True)

    # on credit
    second = completed()
    page.goto(BASE + '/admin/orders/' + second['id'])
    card.get_by_text('Hisob-kitob hali yozilmagan.').wait_for()
    page.select_option('#settle-mode', 'CREDIT')
    check('on credit there is no method and no time to give', page.locator('#settle-method').count() == 0 and page.locator('#settle-time').count() == 0)
    button('Davom etish').click()
    button('Ha, yozilsin').click()
    card.get_by_text('To‘liq qarzga yozilgan').wait_for()
    check('on credit: no payment, all of it charged',
          recorded(second['id']) == 'CREDIT %d 0 | paid 0 | charged %d' % (total, total)
          and sent[-1]['method'] is None and sent[-1]['receivedAt'] is None and sent[-1]['paidUzs'] == '0', recorded(second['id']))

    # a guest's order
    walk_in = lib.complete_order(api, lib.place_order(PRODUCT, name='Mehmon ' + TAG, quantity=2)['id'])
    page.goto(BASE + '/admin/orders/' + walk_in['id'])
    card.get_by_text('Mehmon buyurtmasi faqat to‘liq to‘lanadi.').wait_for()
    check("a guest's order can only be paid in full, and leads to no account",
          page.locator('#settle-mode').is_disabled() and page.input_value('#settle-mode') == 'FULL'
          and card.get_by_role('link', name='Mijoz hisobini ochish').count() == 0)
    page.select_option('#settle-method', 'TRANSFER')
    button('Davom etish').click()
    button('Ha, yozilsin').click()
    card.get_by_text('To‘liq to‘langan').wait_for()
    check("the guest's order is recorded in full",
          recorded(walk_in['id']) == 'FULL %d %d | paid %d | charged 0' % (2 * RETAIL, 2 * RETAIL, 2 * RETAIL), recorded(walk_in['id']))

    # money received in the future
    third = completed()
    page.goto(BASE + '/admin/orders/' + third['id'])
    card.get_by_text('Hisob-kitob hali yozilmagan.').wait_for()
    tomorrow = (datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(days=1, hours=5)).strftime('%Y-%m-%dT%H:%M')
    page.fill('#settle-time', tomorrow)
    button('Davom etish').click()
    check('money cannot have been received tomorrow', 'Pul olingan vaqt kelajakda bo‘lishi mumkin emas.' in card.inner_text()
          and button('Ha, yozilsin').count() == 0)

    # someone else records the order behind the page
    page.reload()
    card.get_by_text('Hisob-kitob hali yozilmagan.').wait_for()
    button('Davom etish').click()
    behind = api.call('POST', '/api/admin/finance/orders/%s/settlement' % third['id'], {
        'operationId': str(uuid.uuid4()), 'confirmed': True, 'expectedVersion': third['version'], 'expectedRevision': 2,
        'mode': 'CREDIT', 'paidUzs': '0', 'method': None, 'receivedAt': None})
    assert behind[0] == 200, behind
    before = len(sent)
    button('Ha, yozilsin').click()
    main.get_by_role('alert').wait_for()
    card.get_by_text('To‘liq qarzga yozilgan').wait_for()
    check('a settlement decided on an older order is refused, the page says so and shows what is true',
          'Buyurtma o‘zgargan' in main.get_by_role('alert').inner_text() and len(sent) == before + 1
          and recorded(third['id']) == 'CREDIT %d 0 | paid 0 | charged %d' % (total, total)
          and button('Ha, yozilsin').count() == 0 and button('Davom etish').count() == 0, recorded(third['id']))
    check('no error on the pages', errors == [], str(errors))
    context.close()

    # wide, in the dark theme, in Russian
    fourth = completed()
    context = browser.new_context(viewport={'width': 1280, 'height': 800}, storage_state=lib.signed_in_state(browser))
    lib.in_uzbek(context, theme='dark', lang='ru')
    page = context.new_page()
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.goto(BASE + '/admin/orders/' + fourth['id'])
    main = page.locator('main')
    main.get_by_role('heading', name='Записать расчёт').wait_for()
    page.select_option('#settle-mode', 'PARTIAL')
    page.fill('#settle-paid', str(BOX))
    main.get_by_role('button', name='Продолжить', exact=True).click()
    main.get_by_role('button', name='Да, записать', exact=True).wait_for()
    page.screenshot(path=lib.pictures() + '/finance-settlement-asked-1280-dark-ru.png', full_page=True)
    check('the question is shown wide, dark and in Russian', 'Записывается в долг' in main.inner_text())
    page.goto(BASE + '/admin/finance/' + CUSTOMER)
    main.get_by_role('heading', name=NAME).wait_for()
    main.get_by_text('Карта').wait_for()
    page.screenshot(path=lib.pictures() + '/finance-account-1280-dark-ru.png', full_page=True)
    debt = 3 * total - BOX
    check('the account counts every charge', 'Текущий долг' in main.inner_text()
          and money(debt) in main.inner_text().replace('\xa0', ' '), main.inner_text()[:300])
    context.close()

    # an employee
    _, login, password = lib.employee(TAG, ['orders.read.all', 'orders.update', 'customers.lookup'])
    context = browser.new_context(viewport={'width': 1280, 'height': 800})
    lib.in_uzbek(context)
    page = context.new_page()
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    asked = []
    page.on('request', lambda r: '/api/admin/finance' in r.url and asked.append(r.url))
    page.goto(BASE + '/admin/login')
    page.get_by_role('radio', name='Xodim', exact=True).check()
    page.fill('#auth-login', login)
    page.fill('#auth-password', password)
    page.locator('main form button[type=submit]').click()
    page.wait_for_url(BASE + '/admin')
    check('an employee is shown no finance section', page.get_by_role('link', name='Moliya', exact=True).count() == 0)
    page.goto(BASE + '/admin/orders/' + fourth['id'])
    main = page.locator('main')
    main.locator('ol li').first.wait_for()
    page.wait_for_timeout(300)
    check('and reads an order without its money', main.locator('section[aria-labelledby=order-payment]').count() == 0 and asked == [], str(asked))
    page.goto(BASE + '/admin/finance')
    main.get_by_role('alert').wait_for()
    check('and is told the section is not theirs when they go there', 'Bu bo‘lim faqat administrator uchun.' in main.get_by_role('alert').inner_text())
    check('no error on the later pages', errors == [], str(errors))
    browser.close()

logged = lib.errors_logged()
if logged is not None:
    check('nothing logged as an error by the application', logged == 0, str(logged))
print('   left in the database: 1 customer, 6 orders, 4 settlements, 1 employee and 1 role of run', TAG)
tally.finish()
