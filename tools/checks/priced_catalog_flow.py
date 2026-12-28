"""The shop's catalog screens at a signed-in customer's own prices, against the real API (Java +
PostgreSQL, throwaway database), in Chromium: a guest sees retail prices, the customer a personal
price was agreed with sees it on the product page and in the catalog, and retail again after
signing out."""
import random, re, sys
import lib
from playwright.sync_api import sync_playwright
sql = lib.sql
tally = lib.Tally(); check = tally.check
tag = '%05d' % random.randrange(10**5)
counts = "select (select count(*) from products)||'/'||(select count(*) from categories)||'/'||(select count(*) from customer_price_overrides)"
before = sql(counts)
admin = lib.administrator()
cat = None; ids = []; made = []
def digits(text): return re.sub(r'\s', '', text)
try:
    st, c = admin.call('POST', '/api/admin/categories', {"nameRu": "Нарх " + tag, "nameUz": "Narx " + tag, "sortOrder": 962, "active": True}); assert st == 201, (st, c); cat = c['item']['id']
    name = 'Narx sinovi ' + tag
    st, r = admin.call('POST', '/api/admin/products', {"sku": 'PCF-%s' % tag, "barcode": None, "categoryId": cat, "nameRu": "Товар " + tag, "nameUz": name, "descriptionRu": None, "descriptionUz": None, "active": True,
        "packType": "A", "piecesPerBox": 720, "blocksPerBox": 12, "piecesPerBlock": 60, "prices": {"retail": {"BOX": "191111", "BLOCK": "16111"}, "wholesale": {"BOX": "181111", "BLOCK": "15111"}}})
    assert st == 201, (st, r); bar = r['item']['id']; ids.append(bar)
    phone = '9%08d' % random.randrange(10**8)
    st, a = admin.call('POST', '/api/admin/accounts', {"role": "CUSTOMER", "displayName": "Narx mijozi " + tag, "phone": phone}); assert st == 201, (st, a); made.append(a['account']['id'])
    password = 'Sinov-%s-%d-Parol' % (tag, random.randrange(10**6))
    api = lib.Api(); st, s = api.login('CUSTOMER', '+998' + phone, a['temporaryPassword']); assert st == 200, (st, s)
    st, s = api.call('POST', '/api/auth/change-password', {"currentPassword": a['temporaryPassword'], "newPassword": password}); assert st == 200, (st, s)
    st, r = admin.call('PUT', '/api/admin/customers/%s/price-overrides/%s/BLOCK' % (a['account']['customerId'], bar), {"priceUzs": "14111", "version": None}); assert st == 200, (st, r)
    lib.forget_sign_in_attempts()

    with sync_playwright() as pw:
        browser = lib.launch(pw)
        context = browser.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
        lib.in_uzbek(context)
        page = context.new_page(); errors = []; asked = []
        page.on('pageerror', lambda e: errors.append(str(e)[:200]))
        page.on('request', lambda q: ('/api/products' in q.url or '/api/catalog/' in q.url) and asked.append(q.url.split('/api/')[1].split('?')[0]))
        def product():
            page.goto(lib.APP + '/product/' + bar); page.get_by_role('heading', name=name, level=1).wait_for()
            return digits(page.locator('main').inner_text())
        def catalog():
            page.goto(lib.APP + '/catalog?q=PCF-' + tag); page.get_by_role('link', name=name).first.wait_for()
            return digits(page.locator('main').inner_text())

        shown = product()
        check('a guest sees the retail prices on the product page', '191111' in shown and '16111' in shown and '14111' not in shown and '181111' not in shown, shown[:300])
        check('read from the public catalog', asked and all(a.startswith('products') for a in asked), str(asked))

        page.goto(lib.APP + '/login'); page.fill('input[name=phone]', '+998' + phone); page.fill('input[name=password]', password)
        page.locator('main form button[type=submit]').click(); page.wait_for_url(lib.APP + '/')
        del asked[:]
        shown = product()
        check('the customer sees the box at the wholesale price and the block at the personal one', '181111' in shown and '14111' in shown and '191111' not in shown and '16111' not in shown and '15111' not in shown, shown[:300])
        check('read from the catalog at the viewer’s prices', 'catalog/products/' + bar in asked and not any(a.startswith('products') for a in asked), str(asked))
        del asked[:]
        listed = catalog()
        check('the catalog page shows the customer’s price too', '191111' not in listed and ('181111' in listed or '14111' in listed), listed[:300])
        check('the page is read at the viewer’s prices', 'catalog/products' in asked and not any(a.startswith('products') for a in asked), str(asked))

        page.goto(lib.APP + '/account'); page.locator('main').get_by_role('button', name='Chiqish', exact=True).click()
        page.wait_for_function("() => !document.body.innerText.includes('Narx mijozi')")
        del asked[:]
        shown = product()
        check('after signing out the retail prices are back', '191111' in shown and '16111' in shown and '14111' not in shown, shown[:300])
        check('read from the public catalog again', asked and all(a.startswith('products') for a in asked), str(asked))
        check('no error in the page', errors == [], str(errors))
        browser.close()
    logged = lib.errors_logged()
    if logged is not None: check('nothing logged as an error by the application', logged == 0, str(logged))
finally:
    if ids:
        inlist = ','.join("'%s'" % i for i in ids)
        sql("begin; delete from customer_price_overrides where product_id in (%s); delete from product_prices where product_id in (%s); delete from products where id in (%s); commit;" % (inlist, inlist, inlist))
    if cat: sql("delete from categories where id='%s'" % cat)
    kept = lib.remove_accounts(made)
    print('products/categories/personal prices:', before, '→', sql(counts), '(%d account that signed in stays: the audit log names it)' % kept)
tally.finish()
