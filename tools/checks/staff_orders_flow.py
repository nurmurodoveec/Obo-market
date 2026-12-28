"""The order screens of the workspace against the real API (Java + PostgreSQL, throwaway database), in Chromium.

Places orders the way a guest's browser does, then handles them through the pages as the
administrator, and looks at them as an employee. The orders and the employee it makes stay.
"""
import random

import lib
from playwright.sync_api import sync_playwright

BASE = lib.APP
sql = lib.sql
tally = lib.Tally()
check = tally.check
TAG = '%05d' % random.randrange(10 ** 5)
NAME = 'Oqim %s' % TAG
PRODUCT = sql("select id from products where sku = 'SAMPLE-A01'")


def stored(order):
    return sql("select status || ' v' || version from orders where id = '%s'" % order)


first = lib.place_order(PRODUCT, name=NAME)
driven = lib.place_order(PRODUCT, 'DRIVER', name=NAME, quantity=2)
api = lib.administrator()
with sync_playwright() as pw:
    browser = lib.launch(pw)
    context = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
    lib.in_uzbek(context)
    page = context.new_page()
    errors = []
    sent = []
    page.on('pageerror', lambda error: errors.append(str(error)[:200]))
    page.on('request', lambda r: '/transitions' in r.url and sent.append(r.post_data))
    lib.sign_in(page)
    main = page.locator('main')
    button = lambda name: main.get_by_role('button', name=name, exact=True)
    status = lambda: main.locator('[data-status]').first.inner_text()
    yes = lambda: button('Ha').click()

    # the list
    page.get_by_role('navigation', name='Boshqaruv bo‘limlari').get_by_role('link', name='Buyurtmalar').click()
    page.wait_for_url(BASE + '/admin/orders')
    main.get_by_role('heading', name='Buyurtmalar', exact=True).wait_for()
    check('reached from the sections of the workspace', True)
    waiting = main.get_by_role('region', name='Kutayotgan buyurtmalar')
    waiting.wait_for()
    counted = sql("select count(*) filter (where status = 'NEW') || ' ' || count(*) filter (where status = 'CONFIRMED') from orders")
    shown = ' '.join(waiting.get_by_role('button').nth(i).locator('strong').inner_text() for i in (0, 1))
    check('the overview counts what the database holds', shown == counted, '%s | %s' % (shown, counted))
    page.fill('#orders-search', NAME)
    page.keyboard.press('Enter')
    main.get_by_text('Buyurtmalar: 2', exact=True).wait_for()
    check('the two orders are found by the name left with them', '?q=Oqim' in page.url, page.url)
    page.select_option('#orders-sort', 'total_desc')
    page.wait_for_url('**sort=total_desc**')
    main.locator('ul li a').first.get_by_text('Haydovchi orqali yetkazish').wait_for()
    row = main.locator('ul li a').first.inner_text().replace('\xa0', ' ')
    check('the largest first, with its state, its total and what is owed',
          'Yangi' in row and NAME in row and 'Qoldi:' in row and 'so‘m' in row, row)
    listed = page.url

    # one order
    main.locator('ul li a', has_text='Do‘kondan olib ketish').click()
    page.wait_for_url(BASE + '/admin/orders/' + first['id'])
    # The list stays on the screen until the order's page is ready; wait for the page itself.
    main.get_by_role('heading', name='Tovarlar', exact=True).wait_for()
    text = main.inner_text().replace('\xa0', ' ')
    check('the order shows who, what and how it began',
          NAME in text and 'SAMPLE-A01' in text and 'Buyurtma berildi' in text and 'Mehmon' in text, text[:400])
    check('a new order has no sheet yet', main.get_by_role('link', name='Yig‘ish varaqasi').count() == 0)
    check('the way back is the list as it was left',
          BASE + main.get_by_role('link', name='Buyurtmalar', exact=True).get_attribute('href') == listed, listed)
    button('Tasdiqlash').click()
    main.get_by_text('Yangi → Tasdiqlangan. Davom etasizmi?').wait_for()
    check('nothing is sent until the question is answered', sent == [] and stored(first['id']) == 'NEW v1', str(sent))
    button('Yo‘q').click()
    button('Tasdiqlash').click()
    yes()
    button('Yig‘ishni boshlash').wait_for()
    check('confirmed, on the version the page was showing',
          stored(first['id']) == 'CONFIRMED v2' and sent == ['{"expectedVersion":1,"status":"CONFIRMED"}'] and status() == 'Tasdiqlangan', str(sent))
    check('the history says who did it', 'Yangi → Tasdiqlangan' in main.inner_text() and lib.ADMIN_LOGIN in main.inner_text())

    # the sheet
    main.get_by_role('link', name='Yig‘ish varaqasi').click()
    page.wait_for_url(BASE + '/admin/orders/%s/print' % first['id'])
    sheet = main.get_by_role('article')
    sheet.wait_for()
    check('the sheet names the order and lists its line',
          first['number'] in sheet.inner_text() and 'SAMPLE-A01' in sheet.inner_text() and 'Topshirdi' in sheet.inner_text())
    # Ends in a number: an expression that ends in a function would be called by the evaluation.
    page.evaluate('window.printed = 0; window.print = () => { window.printed += 1 }; 0')
    button('Chop etish').click()
    check('the button asks the browser to print', page.evaluate('window.printed') == 1, str(page.evaluate('window.printed')))
    page.emulate_media(media='print')
    check('on paper there is only the sheet',
          not page.get_by_role('navigation', name='Boshqaruv bo‘limlari').is_visible() and not button('Chop etish').is_visible() and sheet.is_visible())
    page.screenshot(path=lib.pictures() + '/staff-order-sheet-print.png', full_page=True)
    page.emulate_media(media='screen')
    check('reading and printing changed nothing', stored(first['id']) == 'CONFIRMED v2')
    main.get_by_role('link', name='Buyurtma', exact=True).click()

    # gathering, which cannot be finished here yet
    button('Yig‘ishni boshlash').click()
    yes()
    button('Tayyor deb belgilash').wait_for()
    check('gathering begun', stored(first['id']) == 'PREPARING v3' and status() == 'Yig‘ilmoqda')
    check('“ready” waits for every line to be gathered, and the page says so',
          button('Tayyor deb belgilash').is_disabled() and main.get_by_text('to‘liq yig‘ilgan deb belgilanmaguncha').count() == 1)
    page.screenshot(path=lib.pictures() + '/staff-order-390.png', full_page=True)

    # someone else changes the order behind the page
    behind = api.call('POST', '/api/admin/orders/%s/transitions' % first['id'],
                      {'expectedVersion': 3, 'status': 'CANCELLED', 'reason': 'Boshqa oynadan'})
    assert behind[0] == 200, behind
    button('Buyurtmani bekor qilish').click()
    page.fill('#cancel-reason', 'Sahifadan')
    yes()
    main.get_by_role('alert').wait_for()
    check('a change decided on an older version is refused, and the page says so',
          'Buyurtma shu orada o‘zgardi' in main.get_by_role('alert').inner_text() and stored(first['id']) == 'CANCELLED v4')
    main.get_by_text('Boshqa oynadan').wait_for()
    check('and shows the order as it is now, with nothing more to do',
          status() == 'Bekor qilingan' and button('Buyurtmani bekor qilish').count() == 0
          and main.get_by_role('link', name='Yig‘ish varaqasi').count() == 0)

    # cancelling, with its reason
    page.goto(BASE + '/admin/orders/' + driven['id'])
    button('Buyurtmani bekor qilish').click()
    main.get_by_text('Buyurtma bekor qilinadi. Buni qaytarib bo‘lmaydi.').wait_for()
    before = len(sent)
    yes()
    check('no cancelling without a reason', len(sent) == before and stored(driven['id']) == 'NEW v1')
    page.fill('#cancel-reason', '   ')
    yes()
    check('nor with spaces for one', len(sent) == before and stored(driven['id']) == 'NEW v1')
    page.fill('#cancel-reason', '  Mijoz voz kechdi  ')
    yes()
    main.get_by_text('Mijoz voz kechdi').wait_for()
    check('cancelled with the reason, trimmed',
          stored(driven['id']) == 'CANCELLED v2' and sent[-1] == '{"expectedVersion":1,"status":"CANCELLED","reason":"Mijoz voz kechdi"}'
          and sql("select reason from order_events where order_id = '%s' and to_status = 'CANCELLED'" % driven['id']) == 'Mijoz voz kechdi', sent[-1])

    # an order that does not exist
    page.goto(BASE + '/admin/orders/' + PRODUCT)
    main.get_by_text('Buyurtma topilmadi.').wait_for()
    check('an order that does not exist is said to be not found', True)
    check('no error on the pages', errors == [], str(errors))
    context.close()

    # an employee
    _, login, password = lib.employee(TAG, ['orders.read.all'])
    third = lib.place_order(PRODUCT, name=NAME)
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
    sections = page.get_by_role('navigation', name='Boshqaruv bo‘limlari')
    sections.get_by_role('link', name='Buyurtmalar').wait_for()
    check('an employee whose roles let them see orders is offered the section, and no other',
          sections.get_by_role('link', name='Hisoblar').count() == 0 and sections.get_by_role('link', name='Mahsulotlar').count() == 0)
    page.goto(BASE + '/admin/orders?q=' + NAME.replace(' ', '%20'))
    main = page.locator('main')
    main.get_by_text('Buyurtmalar: 3', exact=True).wait_for()
    check('the employee sees the orders, without the overview or the money',
          main.get_by_role('region', name='Kutayotgan buyurtmalar').count() == 0 and 'Qoldi' not in main.inner_text())
    page.goto(BASE + '/admin/orders/' + third['id'])
    main.get_by_text('Buyurtma holatini faqat administrator o‘zgartiradi.').wait_for()
    check('and reads one, but is offered no way to change it',
          main.get_by_role('button', name='Tasdiqlash').count() == 0 and main.get_by_role('button', name='Buyurtmani bekor qilish').count() == 0
          and stored(third['id']) == 'NEW v1')
    page.screenshot(path=lib.pictures() + '/staff-order-employee-1280.png', full_page=True)
    check('no error on the employee’s pages', errors == [], str(errors))
    browser.close()

logged = lib.errors_logged()
if logged is not None:
    check('nothing logged as an error by the application', logged == 0, str(logged))
print('   left in the database: 3 orders, 1 employee and 1 role of run', TAG)
tally.finish()
