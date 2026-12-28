"""Correcting an order through the pages of the workspace against the real API (Java + PostgreSQL, throwaway database), in Chromium.

Places orders the way a guest's browser does, then takes one from new to completed as the
administrator: fewer of a line, a line taken out, everything gathered, ready, completed. The
orders and the employee it makes stay.
"""
import json
import random

import lib
from playwright.sync_api import sync_playwright

BASE = lib.APP
sql = lib.sql
tally = lib.Tally()
check = tally.check
TAG = '%05d' % random.randrange(10 ** 5)
NAME = 'Tuzatish oqimi %s' % TAG
FIRST = sql("select id from products where sku = 'SAMPLE-A01'")
SECOND = sql("select id from products where sku = 'SAMPLE-A02'")
BOX = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BOX' and tier = 'RETAIL'" % FIRST))
BLOCK = int(sql("select price_uzs from product_prices where product_id = '%s' and unit = 'BLOCK' and tier = 'RETAIL'" % SECOND))


def stored(order):
    return sql(
        "select status || ' v' || version || ' r' || current_revision || ' ' || total_uzs || ' ' || "
        "(select string_agg(i.position || 'x' || i.quantity || '/' || i.fulfilled_quantity || coalesce(i.fulfillment_source::text, '-'), ',' "
        "order by i.position) from order_items i where i.order_id = o.id and i.revision = o.current_revision) "
        "from orders o where id = '%s'" % order)


def money(amount):
    return '{:,}'.format(amount).replace(',', ' ')


def place():
    return lib.place_order(FIRST, name=NAME, quantity=3, more=[(SECOND, 'BLOCK', 2)])


order = place()
one = order['id']
total = 3 * BOX + 2 * BLOCK
api = lib.administrator()
with sync_playwright() as pw:
    browser = lib.launch(pw)
    context = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
    lib.in_uzbek(context)
    page = context.new_page()
    errors = []
    sent = []
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.on('request', lambda r: r.method == 'POST' and '/corrections' in r.url and sent.append(json.loads(r.post_data)))
    lib.sign_in(page)
    main = page.locator('main')
    button = lambda name: main.get_by_role('button', name=name, exact=True)
    status = lambda: main.locator('[data-status]').first.inner_text()
    text = lambda: main.inner_text().replace('\xa0', ' ')
    group = lambda sku: main.get_by_role('group').filter(has_text=sku)
    field = lambda sku, label: group(sku).get_by_label(label, exact=True)
    yes = lambda: button('Ha').click()

    def save(reason):
        page.fill('#correction-reason', reason)
        button('Tuzatishni saqlash').click()

    page.goto(BASE + '/admin/orders/' + one)
    main.get_by_role('heading', name='Tovarlar', exact=True).wait_for()

    # fewer of a line
    button('Tuzatish').click()
    check('the lines open as the order has them',
          field('SAMPLE-A01', 'Miqdor').input_value() == '3' and field('SAMPLE-A02', 'Miqdor').input_value() == '2'
          and field('SAMPLE-A01', 'Yig‘ildi').input_value() == '0' and field('SAMPLE-A01', 'Qayerdan').is_disabled())
    check('nothing to save yet, and the steps wait',
          button('Tuzatishni saqlash').is_disabled() and 'Hali hech narsa o‘zgartirilmadi.' in text()
          and button('Tasdiqlash').count() == 0 and button('Buyurtmani bekor qilish').count() == 0)
    field('SAMPLE-A01', 'Miqdor').fill('ikki')
    check('a quantity that is no number is said to be wrong',
          'Miqdor 0 yoki undan katta butun son bo‘lsin.' in group('SAMPLE-A01').inner_text() and button('Tuzatishni saqlash').is_disabled())
    field('SAMPLE-A01', 'Miqdor').fill('2')
    field('SAMPLE-A01', 'Yig‘ildi').fill('3')
    check('more gathered than ordered is said to be wrong',
          'Yig‘ilgani 0 dan miqdorgacha' in group('SAMPLE-A01').inner_text() and button('Tuzatishni saqlash').is_disabled())
    field('SAMPLE-A01', 'Yig‘ildi').fill('0')
    total2 = 2 * BOX + 2 * BLOCK
    check('the page says what the order will come to', '%s → %s so‘m' % (money(total), money(total2)) in text(), text()[-400:])
    page.screenshot(path=lib.pictures() + '/staff-order-correcting-390.png', full_page=True)
    button('Tuzatishni saqlash').click()
    check('nothing is sent without a reason', sent == [] and stored(one).startswith('NEW v1 r1'), stored(one))
    save('  Bir quti qolmagan  ')
    button('Tasdiqlash').wait_for()
    check('saved on the version the page was showing, with every line named',
          sent == [{'expectedVersion': 1, 'reason': 'Bir quti qolmagan', 'items': [
              {'position': 1, 'quantity': 2, 'fulfilledQuantity': 0, 'fulfillmentSource': None},
              {'position': 2, 'quantity': 2, 'fulfilledQuantity': 0, 'fulfillmentSource': None}]}]
          and stored(one) == 'NEW v2 r2 %d 1x2/0-,2x2/0-' % total2, '%s | %s' % (sent, stored(one)))
    check('the order shows its new total and the correction in its history',
          'Jami\n%s so‘m' % money(total2) in text() and 'Buyurtma tuzatildi' in text() and 'Bir quti qolmagan' in text()
          and 'Jami: %s → %s so‘m' % (money(total), money(total2)) in text() and lib.ADMIN_LOGIN in text(), text()[-500:])

    # a line taken out
    button('Tuzatish').click()
    field('SAMPLE-A02', 'Miqdor').fill('0')
    check('a line with none left is said to be taken out',
          'Bu qator buyurtmadan olib tashlanadi.' in group('SAMPLE-A02').inner_text() and field('SAMPLE-A02', 'Yig‘ildi').is_disabled())
    save('Ikkinchisi yo‘q')
    button('Tasdiqlash').wait_for()
    check('the line is gone from the order', stored(one) == 'NEW v3 r3 %d 1x2/0-' % (2 * BOX) and 'SAMPLE-A02' not in text(), stored(one))

    # put away without saving
    button('Tuzatish').click()
    field('SAMPLE-A01', 'Miqdor').fill('9')
    button('Tuzatmasdan yopish').click()
    button('Tasdiqlash').wait_for()
    check('put away without saving, nothing is sent', len(sent) == 2 and stored(one).startswith('NEW v3 r3'))

    # confirmed, gathered, ready, completed
    button('Tasdiqlash').click()
    yes()
    button('Yig‘ishni boshlash').click()
    yes()
    button('Tayyor deb belgilash').wait_for()
    check('“ready” waits for the lines to be gathered', button('Tayyor deb belgilash').is_disabled() and stored(one).startswith('PREPARING v5'))
    button('Tuzatish').click()
    main.get_by_role('group', name='Hammasi yig‘ildi:').get_by_role('button', name='do‘kon va ombordan', exact=True).click()
    check('one press marks every line gathered, from where it says',
          field('SAMPLE-A01', 'Yig‘ildi').input_value() == '2' and field('SAMPLE-A01', 'Qayerdan').input_value() == 'BOTH')
    save('Yig‘ildi')
    button('Tayyor deb belgilash').wait_for()
    check('gathered', stored(one) == 'PREPARING v6 r4 %d 1x2/2BOTH' % (2 * BOX)
          and 'Yig‘ildi: 2 / 2 (do‘kon va ombordan)' in text() and button('Tayyor deb belgilash').is_enabled(), stored(one))
    button('Tayyor deb belgilash').click()
    yes()
    button('Yakunlash').wait_for()
    check('ready', stored(one).startswith('READY v7 r4') and status() == 'Tayyor')
    button('Tuzatish').click()
    field('SAMPLE-A01', 'Yig‘ildi').fill('1')
    check('a ready order may not be left partly gathered',
          'Tayyor buyurtmada qolgan har bir qator to‘liq yig‘ilgan bo‘lishi kerak.' in group('SAMPLE-A01').inner_text()
          and button('Tuzatishni saqlash').is_disabled())
    button('Tuzatmasdan yopish').click()
    button('Yakunlash').click()
    yes()
    main.get_by_text('Tayyor → Yakunlangan').wait_for()
    check('completed, from new, through the pages alone',
          stored(one) == 'COMPLETED v8 r4 %d 1x2/2BOTH' % (2 * BOX) and status() == 'Yakunlangan', stored(one))
    check('a completed order is not offered for correcting', button('Tuzatish').count() == 0 and button('Buyurtmani bekor qilish').count() == 0)
    main.get_by_role('link', name='Yig‘ish varaqasi').click()
    sheet = main.get_by_role('article')
    sheet.wait_for()
    check('the sheet lists the order as corrected', 'SAMPLE-A01' in sheet.inner_text() and 'SAMPLE-A02' not in sheet.inner_text())

    # someone else corrects the order behind the page
    other = place()['id']
    page.goto(BASE + '/admin/orders/' + other)
    button('Tuzatish').click()
    field('SAMPLE-A01', 'Miqdor').fill('1')
    behind = api.call('POST', '/api/admin/orders/%s/corrections' % other, {
        'expectedVersion': 1, 'reason': 'Boshqa oynadan', 'items': [
            {'position': 1, 'quantity': 5, 'fulfilledQuantity': 0, 'fulfillmentSource': None},
            {'position': 2, 'quantity': 2, 'fulfilledQuantity': 0, 'fulfillmentSource': None}]})
    assert behind[0] == 200, behind
    save('Sahifadan')
    main.get_by_role('alert').wait_for()
    check('a correction decided on an older version is refused, and the page says so',
          'Buyurtma shu orada o‘zgardi' in main.get_by_role('alert').inner_text() and stored(other).startswith('NEW v2 r2'), stored(other))
    page.wait_for_function("document.querySelector('fieldset input')?.value === '5'")
    check('and starts over from the order as it is now',
          field('SAMPLE-A01', 'Miqdor').input_value() == '5' and page.input_value('#correction-reason') == '')
    check('no error on the pages', errors == [], str(errors))
    context.close()

    # wide, in the dark theme
    context = browser.new_context(viewport={'width': 1280, 'height': 800}, storage_state=lib.signed_in_state(browser))
    lib.in_uzbek(context, theme='dark')
    page = context.new_page()
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.goto(BASE + '/admin/orders/' + other)
    main = page.locator('main')
    button('Tuzatish').click()
    main.get_by_role('group').filter(has_text='SAMPLE-A01').get_by_label('Yig‘ildi', exact=True).fill('6')
    page.screenshot(path=lib.pictures() + '/staff-order-correcting-1280-dark.png', full_page=True)
    check('the form is shown wide and dark too', button('Tuzatishni saqlash').is_disabled())
    context.close()

    # an employee
    _, login, password = lib.employee(TAG, ['orders.read.all', 'orders.pick'])
    context = browser.new_context(viewport={'width': 1280, 'height': 800})
    lib.in_uzbek(context)
    page = context.new_page()
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.goto(BASE + '/admin/login')
    page.get_by_role('radio', name='Xodim', exact=True).check()
    page.fill('#auth-login', login)
    page.fill('#auth-password', password)
    page.locator('main form button[type=submit]').click()
    page.wait_for_url(BASE + '/admin')
    page.goto(BASE + '/admin/orders/' + other)
    main = page.locator('main')
    main.get_by_text('Buyurtma holatini faqat administrator o‘zgartiradi.').wait_for()
    check('an employee who may gather reads the order but is not offered to correct it',
          main.get_by_role('button', name='Tuzatish').count() == 0 and 'SAMPLE-A01' in main.inner_text())
    check('no error on the employee’s pages', errors == [], str(errors))
    browser.close()

logged = lib.errors_logged()
if logged is not None:
    check('nothing logged as an error by the application', logged == 0, str(logged))
print('   left in the database: 2 orders, 1 employee and 1 role of run', TAG)
tally.finish()
