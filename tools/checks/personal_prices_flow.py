"""The personal prices screen against the real API (Java + PostgreSQL, throwaway database), in Chromium."""
import os, subprocess, sys
import lib
from playwright.sync_api import sync_playwright
BASE = lib.APP
PW = lib.ADMIN_PASSWORD
sql = lib.sql
tally = lib.Tally(); check = tally.check
CUSTOMER = sql("select c.id from customers c where c.display_name='Namuna mijoz'")
WHOLESALE0 = sql("select wholesale_approved from customers where id='%s'" % CUSTOMER)
A = sql("select id||'|'||name_uz||'|'||pieces_per_block from products where sku='SAMPLE-A01'").split('|')
B = sql("select id||'|'||name_uz||'|'||pieces_per_box from products where sku='SAMPLE-B02'").split('|')
def mine(): return sql("select coalesce(string_agg(p.sku||' '||o.unit||' '||o.special_price_uzs||' v'||o.version, ', ' order by p.sku, o.unit),'') from customer_price_overrides o join products p on p.id=o.product_id where o.customer_id='%s'" % CUSTOMER)
def audit(): return sql("select coalesce(string_agg(action||':'||n, ' ' order by action),'') from (select action, count(*) n from audit_log where action like 'CATALOG_OVERRIDE%' group by action) x")
def counts(a): return {k: int(v) for k, v in (part.split(':') for part in a.split())} if a else {}
def clean(): sql("delete from customer_price_overrides where customer_id='%s'" % CUSTOMER)
before = sql("select (select count(*) from products)||'/'||(select count(*) from customer_price_overrides)")
clean(); sql('delete from auth_rate_limit_buckets'); audit0 = counts(audit())
PRICES = '%s/admin/accounts/%s/prices' % (BASE, CUSTOMER)
try:
    with sync_playwright() as pw:
        b = lib.launch(pw)
        c = b.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
        c.add_init_script("try{if(!localStorage.getItem('obo:language:v1'))localStorage.setItem('obo:language:v1','uz')}catch(e){}")
        p = c.new_page(); errs = []; sent = []
        p.on('pageerror', lambda e: errs.append(str(e)[:200]))
        p.on('request', lambda r: '/price-overrides' in r.url and r.method != 'GET' and sent.append((r.method, r.url.split('/price-overrides')[1], r.post_data or '')))
        p.goto(BASE + '/admin/login'); p.get_by_role('radio', name='Administrator', exact=True).check(); p.fill('#auth-login', lib.ADMIN_LOGIN); p.fill('#auth-password', PW); p.locator('main form button[type=submit]').click(); p.wait_for_url(BASE + '/admin')
        row = lambda name: p.locator('main li:has(> button)', has_text=name)
        summary = lambda name: p.get_by_role('button', name=name, exact=True)
        said = lambda: p.get_by_role('status').inner_text()
        amount = lambda: p.get_by_label('Kelishilgan narx, so‘m')
        save = lambda: p.get_by_role('button', name='Saqlash', exact=True).click()
        def find(q, name):
            p.get_by_role('button', name='Narx qo‘shish', exact=True).click(); p.fill('#new-price-search', q); p.keyboard.press('Enter')
            p.get_by_role('button', name=name).first.click(); amount().wait_for()
        packages = lambda: p.evaluate("[...document.querySelectorAll('input[name=new-price-unit]')].map(i => i.value)")
        unit = lambda words: p.locator('label:has(input[name=new-price-unit])', has_text=words).click()

        # from the accounts list
        p.goto(BASE + '/admin/accounts?q=Namuna'); summary('Namuna mijoz').click(); p.get_by_role('link', name='Shaxsiy narxlar').click()
        p.wait_for_url(PRICES); p.get_by_role('heading', name='Shaxsiy narxlar').wait_for(); p.get_by_text('Bu mijoz bilan hali narx kelishilmagan.').wait_for()
        check('reached from the customer’s row, by the profile’s id', True)
        check('says who the prices are for', p.locator('main').get_by_text('Namuna mijoz', exact=True).count() == 1)
        check('warns that they do not count without wholesale prices', p.get_by_text('hali ulgurji narx berilmagan').count() == 1)
        check('leads back to the list as it was', p.get_by_role('link', name='Hisoblar', exact=True).get_attribute('href') == '/admin/accounts?q=Namuna')

        # a new price for a block of a type-A product
        find('SAMPLE-A01', A[1])
        check('a type-A product is offered by the box and the block', packages() == ['BOX', 'BLOCK'], str(packages()))
        unit('blok'); least = (int(A[2]) + 1) // 2
        amount().fill(str(least - 1)); save()
        p.get_by_text('Narx kamida %d so‘m bo‘lsin' % least).wait_for()
        check('a price that leaves the piece worth nothing is refused before it is sent', sent == [] and mine() == '', str(sent))
        amount().fill('14 500'); save(); p.get_by_role('status').wait_for()
        check('the price is agreed', said() == 'Narx saqlandi: %s.' % A[1] and mine() == 'SAMPLE-A01 BLOCK 14500 v1', said() + ' | ' + mine())
        check('sent as whole so‘m in digits, as a first agreement', sent[-1][0] == 'PUT' and sent[-1][1] == '/%s/BLOCK' % A[0] and sent[-1][2] == '{"priceUzs":"14500","version":null}', str(sent[-1]))
        summary(A[1]).wait_for()
        listed = sql("select price_uzs from product_prices where product_id='%s' and tier='WHOLESALE' and unit='BLOCK'" % A[0])
        about = row(A[1]).inner_text().replace('\xa0', ' ')
        check('the row shows the package, the price and the listed price', 'blok' in about and '14 500 so‘m' in about and ('Ulgurji narx: %s so‘m' % format(int(listed), ',').replace(',', ' ')) in about, about)

        # a type-B product, by the box
        find('SAMPLE-B02', B[1])
        check('a type-B product is offered by the box and the piece', packages() == ['BOX', 'PIECE'], str(packages()))
        leastB = (int(B[2]) + 1) // 2; amount().fill(str(leastB - 1)); save(); p.get_by_text('Narx kamida %d so‘m bo‘lsin' % leastB).wait_for()
        amount().fill(str(leastB)); n = len(sent); save(); p.get_by_text('Narx saqlandi: %s.' % B[1]).wait_for()
        check('the least price itself is accepted by the API too', len(sent) == n + 1 and 'SAMPLE-B02 BOX %d v1' % leastB in mine(), mine())
        p.get_by_text('Kelishilgan narxlar: 2').wait_for(); check('the list counts two prices', True)

        # the same package again through the form: a change, not a second price
        find('SAMPLE-A01', A[1]); unit('blok'); p.get_by_text('Bu qadoq uchun 14 500 so‘m kelishilgan').wait_for()
        check('says what saving will replace, and starts from it', amount().input_value().replace('\xa0', ' ') == '14 500')
        amount().fill('14000'); save(); p.get_by_role('status').wait_for()
        check('the agreed price is changed on its version', 'SAMPLE-A01 BLOCK 14000 v2' in mine() and sent[-1][2] == '{"priceUzs":"14000","version":1}', mine() + str(sent[-1]))

        # changed in its row
        p.get_by_text('14 000 so‘m').wait_for(); summary(A[1]).click(); p.get_by_role('button', name='Narxni o‘zgartirish').click()
        amount().fill('13500'); save(); p.get_by_text('13 500 so‘m').wait_for()
        check('changed in its row', 'SAMPLE-A01 BLOCK 13500 v3' in mine() and summary(A[1]).get_attribute('aria-expanded') == 'true', mine())

        # someone else changed it meanwhile
        sql("update customer_price_overrides set special_price_uzs=13000, version=version+1 where customer_id='%s' and product_id='%s'" % (CUSTOMER, A[0]))
        p.get_by_role('button', name='Narxni o‘zgartirish').click(); amount().fill('12000'); save(); p.get_by_role('alert').wait_for()
        check('a change on an old version is dropped, and says so', 'Bu narx orada o‘zgargan' in p.get_by_role('alert').inner_text() and 'SAMPLE-A01 BLOCK 13000 v4' in mine(), mine())
        p.get_by_text('13 000 so‘m').wait_for()
        check('the list was read again and the row is folded', summary(A[1]).get_attribute('aria-expanded') == 'false')

        # withdrawn
        summary(B[1]).click(); check('beginning something else takes the notice away', p.get_by_role('alert').count() == 0)
        row(B[1]).get_by_role('button', name='Olib tashlash').click(); q = p.get_by_role('group'); asked = q.inner_text()
        check('asks before withdrawing, naming the product and the package', '“%s” (quti)' % B[1] in asked and 'SAMPLE-B02' in mine(), asked)
        q.get_by_role('button', name='Olib tashlash').click(); p.get_by_text('Narx olib tashlandi: %s.' % B[1]).wait_for(); p.get_by_text('Kelishilgan narxlar: 1').wait_for()
        check('withdrawn with its version', 'SAMPLE-B02' not in mine() and sent[-1][0] == 'DELETE' and sent[-1][2] == '{"version":1}', mine() + str(sent[-1]))

        # withdrawn by someone else meanwhile
        clean(); summary(A[1]).click(); row(A[1]).get_by_role('button', name='Olib tashlash').click(); p.get_by_role('group').get_by_role('button', name='Olib tashlash').click()
        p.get_by_role('alert').wait_for(); p.get_by_text('Kelishilgan narxlar: 0').wait_for()
        check('a price that is gone already: says so and reads the list again', 'topilmadi' in p.get_by_role('alert').inner_text())

        # the wholesale customer: no warning
        sql("update customers set wholesale_approved=true where id='%s'" % CUSTOMER)
        p.goto(BASE + '/admin/accounts?q=Namuna'); summary('Namuna mijoz').click(); p.get_by_role('link', name='Shaxsiy narxlar').click(); p.get_by_text('Kelishilgan narxlar: 0').wait_for()
        check('no warning for a customer with wholesale prices', p.get_by_text('hali ulgurji narx berilmagan').count() == 0)

        # opened by its address, and an address that names nobody
        p.reload(); p.get_by_text('Kelishilgan narxlar: 0').wait_for()
        check('reloaded, the page still knows who the customer is and where the list was', p.locator('main').get_by_text('Namuna mijoz', exact=True).count() == 1 and p.get_by_role('link', name='Hisoblar', exact=True).get_attribute('href') == '/admin/accounts?q=Namuna')
        fresh = c.new_page(); fresh.goto(PRICES); fresh.get_by_text('Kelishilgan narxlar: 0').wait_for()
        fresh.locator('main').get_by_text('Namuna mijoz', exact=True).wait_for()
        check('opened by its address in a new tab: the prices, with the name read from the profile', fresh.get_by_role('link', name='Hisoblar', exact=True).get_attribute('href') == '/admin/accounts' and fresh.get_by_text('hali ulgurji narx berilmagan').count() == 0)
        fresh.close()
        p.goto('%s/admin/accounts/%s/prices' % (BASE, A[0])); p.get_by_role('alert').wait_for()
        check('an address that names no customer says so', p.get_by_role('alert').inner_text() == 'Bunday mijoz topilmadi.' and p.get_by_role('button', name='Narx qo‘shish').count() == 0)
        p.goto(BASE + '/admin/accounts/not-an-id/prices'); p.wait_for_url(BASE + '/admin')
        check('an address that is no id leads back to the workspace', True)

        a = counts(audit()); grew = {k: a.get(k, 0) - audit0.get(k, 0) for k in a}
        # set: A first, B first, A through the form, A in its row = 4; deleted: B = 1 (the SQL changes write no lines)
        check('the history has a line for each change made here', grew.get('CATALOG_OVERRIDE_SET') == 4 and grew.get('CATALOG_OVERRIDE_DELETED') == 1, str(grew))
        check('no errors on the pages', errs == [], str(errs))
        b.close()
finally:
    clean(); sql("update customers set wholesale_approved=%s where id='%s'" % ('true' if WHOLESALE0 == 't' else 'false', CUSTOMER))
    after = sql("select (select count(*) from products)||'/'||(select count(*) from customer_price_overrides)")
    print('products/personal prices before', before, 'after', after, '| wholesale flag back to', sql("select wholesale_approved from customers where id='%s'" % CUSTOMER))
tally.finish()
