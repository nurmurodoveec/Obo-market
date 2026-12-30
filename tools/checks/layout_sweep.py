"""Looks at every staff screen at eight widths, in four languages and both themes, and reports
what does not fit: sideways scrolling, parts past the edge, touch targets under 44 px, clipped text,
errors on the page. Give `<width>-<language>` (for example `390-ru`) to look at one combination."""
import os, subprocess, sys
import lib
from playwright.sync_api import sync_playwright
BASE = lib.APP
PROBLEMS = """() => {
  const scrolls = e => { for (let p = e.parentElement; p; p = p.parentElement) { if (['auto','scroll'].includes(getComputedStyle(p).overflowX)) return true } return false }
  const shown = e => { const r = e.getBoundingClientRect(); return r.width > 0 && r.height > 0 && getComputedStyle(e).visibility !== 'hidden' }
  const wide = document.documentElement.scrollWidth > innerWidth
  const past = [...document.querySelectorAll('body *')].filter(e => { const r = e.getBoundingClientRect(); return r.width > 0 && (r.right > innerWidth + 1 || r.left < -1) && getComputedStyle(e).position !== 'fixed' && !scrolls(e) && getComputedStyle(e).clip === 'auto' && !e.closest('.visually-hidden') }).map(e => e.tagName + '.' + String(e.className).slice(0, 24)).slice(0, 4)
  // What is tapped: a control itself, or the row that holds it when the row is the target.
  const targets = [...document.querySelectorAll('main button, main a, aside a, main select, main input:not([type=radio]):not([type=checkbox]):not([type=file]), main textarea, main label:has(input[type=checkbox]), main label:has(input[type=file]), main label:has(input[type=radio])')]
  const small = targets.filter(shown).filter(e => (e.closest('[data-row]') || e).getBoundingClientRect().height < 43.5).map(e => e.tagName + ':' + (e.textContent || e.id).trim().slice(0, 16) + ':' + Math.round(e.getBoundingClientRect().height))
  const clipped = [...document.querySelectorAll('main *, aside *')].filter(e => shown(e) && e.getBoundingClientRect().width > 2 && !e.closest('.visually-hidden') && e.children.length === 0 && !['INPUT','TEXTAREA','SELECT','IMG','path','svg'].includes(e.tagName) && e.scrollWidth > e.clientWidth + 1 && getComputedStyle(e).overflowX !== 'visible').map(e => e.tagName + ':' + e.textContent.slice(0, 20)).slice(0, 4)
  return { wide, past, small, clipped }
}"""
sql = lib.sql
pid = sql("select id from products where sku='SAMPLE-A01'"); emp = sql("select id from employees order by created_at limit 1")
# What the buttons the sweep presses are called, in each language.
EDIT = {'uz': 'Tahrirlash', 'uzc': 'Таҳрирлаш', 'ru': 'Изменить', 'en': 'Edit'}
RESET = {'uz': 'Parolni tiklash', 'uzc': 'Паролни тиклаш', 'ru': 'Сбросить пароль', 'en': 'Reset password'}
ROLES = {'uz': 'Rollar', 'uzc': 'Роллар', 'ru': 'Роли', 'en': 'Roles'}
CHANGE_PRICE = {'uz': 'Narxni o‘zgartirish', 'uzc': 'Нархни ўзгартириш', 'ru': 'Изменить цену', 'en': 'Change the price'}
WITHDRAW = {'uz': 'Olib tashlash', 'uzc': 'Олиб ташлаш', 'ru': 'Убрать', 'en': 'Withdraw'}
# Two agreed prices for the sweep to look at; taken away again at the end.
CUSTOMER = sql("select id from customers where display_name='Namuna mijoz'"); wafers = sql("select id from products where sku='SAMPLE-B02'")
def no_prices(): sql("delete from customer_price_overrides where customer_id='%s'" % CUSTOMER)
no_prices(); sql("insert into customer_price_overrides (customer_id, product_id, pack_type, unit, special_price_uzs) values ('%s','%s','A','BLOCK',14500), ('%s','%s','B','BOX',9000)" % (CUSTOMER, pid, CUSTOMER, wafers))
# An open order and a confirmed one for the sweep to look at. Orders cannot be removed, so the
# ones a run before left are used again.
def an_order(where):
    return sql("select id from orders where inventory_workflow = 'LEGACY' and %s order by created_at desc limit 1" % where)
OPEN = an_order("status = 'NEW'") or lib.place_order(pid, 'DRIVER', 'Aziz Karimov nomidagi juda uzun nomli ulgurji savdo do‘koni MChJ')['id']
SHEET = an_order("status = 'CONFIRMED'")
if not SHEET:
    SHEET = lib.place_order(pid, 'DRIVER', 'Aziz Karimov nomidagi juda uzun nomli ulgurji savdo do‘koni MChJ', 3)['id']
    answer = lib.administrator().call('POST', '/api/admin/orders/%s/transitions' % SHEET, {'expectedVersion': 1, 'status': 'CONFIRMED'})
    assert answer[0] == 200, answer
# A customer who owes, a completed order waiting to be recorded as paid for and one recorded
# already, for the finance screens. Money records cannot be removed, so a run before is used again.
LONG = 'Aziz Karimov nomidagi juda uzun nomli ulgurji savdo do‘koni MChJ moliya'
DEBTOR = sql("select c.id from customers c where c.display_name = '%s' and exists (select 1 from customer_ledger l where l.customer_id = c.id)" % LONG)
if not DEBTOR:
    import random, uuid
    admin = lib.administrator(); buyer, made = lib.customer(LONG, '94%07d' % random.randrange(10 ** 7)); DEBTOR = made['customerId']
    done = lib.complete_order(admin, lib.place_order(pid, 'DRIVER', LONG, 3, buyer=buyer)['id'])
    answer = admin.call('POST', '/api/admin/finance/orders/%s/settlement' % done['id'], {'operationId': str(uuid.uuid4()), 'confirmed': True,
        'expectedVersion': done['version'], 'expectedRevision': 2, 'mode': 'PARTIAL', 'paidUzs': '1000', 'method': 'TRANSFER', 'receivedAt': '2026-01-05T09:30:00Z'})
    assert answer[0] == 200, answer
    lib.complete_order(admin, lib.place_order(pid, 'DRIVER', LONG, 3, buyer=buyer)['id'])
SETTLED = sql("select s.order_id from order_settlements s join orders o on o.id = s.order_id where o.customer_id = '%s' order by s.created_at limit 1" % DEBTOR)
UNSETTLED = sql("select o.id from orders o where o.customer_id = '%s' and o.status = 'COMPLETED' and not exists (select 1 from order_settlements s where s.order_id = o.id) limit 1" % DEBTOR)
assert SETTLED and UNSETTLED, (SETTLED, UNSETTLED)
WHO = "history.replaceState({usr: {from: '?q=Namuna', name: 'Aziz Karimov nomidagi juda uzun nomli ulgurji savdo do‘koni MChJ', wholesale: false}, key: 'default', idx: 0}, '')"
only = sys.argv[1] if len(sys.argv) > 1 else None; bad = 0; seen = 0
try:
    with sync_playwright() as pw:
        b = lib.launch(pw)
        STATE = lib.signed_in_state(b)
        for w, h in ((320, 640), (360, 760), (390, 844), (768, 1024), (899, 900), (900, 900), (1024, 768), (1440, 900)):
            for lang, theme in (('uz', 'night'), ('uzc', 'day'), ('ru', 'night'), ('en', 'day')):
                if only and only != f'{w}-{lang}': continue
                found = []
                for signed in (True, False):
                    c = b.new_context(viewport={'width': w, 'height': h}, **({'storage_state': STATE} if signed else {}))
                    c.add_init_script("try{localStorage.setItem('obo:theme:v1','%s');localStorage.setItem('obo:language:v1','%s')}catch(e){}" % (theme, lang))
                    p = c.new_page(); errs = []; p.on('pageerror', lambda e: errs.append(str(e)[:160]))
                    def look(name, path, ready, act=None):
                        p.goto(BASE + path); p.wait_for_selector(ready); p.wait_for_timeout(150)
                        if act: act(); p.wait_for_timeout(150)
                        found.append((name, p.evaluate(PROBLEMS)))
                    if signed:
                        look('home', '/admin', 'main h1')
                        look('products', '/admin/products', 'main ul a')
                        look('product', '/admin/products/' + pid, 'main form')
                        look('new product, refused', '/admin/products/new', 'main form', lambda: p.locator('main form button[type=submit]').click())
                        first = lambda: p.locator('main ul > li').first.get_by_role('button').first.click()
                        def then(name):
                            def go(): first(); p.wait_for_timeout(100); p.locator('main ul > li').first.get_by_role('button', name=name, exact=True).click()
                            return go
                        look('categories', '/admin/categories', 'main ul li')
                        look('category unfolded', '/admin/categories', 'main ul li', first)
                        look('category form', '/admin/categories', 'main ul li', then(EDIT[lang]))
                        look('accounts', '/admin/accounts', 'main ul li')
                        look('customers, one unfolded', '/admin/accounts?role=CUSTOMER', 'main ul li', first)
                        look('account asked about', '/admin/accounts?role=CUSTOMER', 'main ul li', then(RESET[lang]))
                        look('new account', '/admin/accounts', 'main ul li', lambda: p.locator('main button').first.click())
                        look('employees', '/admin/employees', 'main ul li')
                        look('employee unfolded', '/admin/employees', 'main ul li', first)
                        look('employee roles', '/admin/employees', 'main ul li', then(ROLES[lang]))
                        look('roles', '/admin/roles', 'main ul li')
                        look('role form', '/admin/roles', 'main ul li', then(EDIT[lang]))
                        look('history', '/admin/history/' + emp, 'main h1')
                        look('orders', '/admin/orders', 'main ul li a')
                        look('orders, none found', '/admin/orders?q=zzzzzz', 'main h1')
                        look('order', '/admin/orders/' + OPEN, 'main ol li')
                        look('order: cancelling asked about', '/admin/orders/' + OPEN, 'main ol li', lambda: p.locator('main button[data-danger=true]').click())
                        look('order: correcting', '/admin/orders/' + OPEN, 'main ol li',
                             lambda: p.locator('main section[aria-labelledby=order-lines] button').first.click())
                        look('order confirmed', '/admin/orders/' + SHEET, 'main ol li')
                        pay = 'main section[aria-labelledby=order-payment] '
                        def partly(ask):
                            def go():
                                p.select_option('#settle-mode', 'PARTIAL'); p.locator(pay + 'form button[type=submit]').click()
                                if ask: p.fill('#settle-paid', '1 000'); p.locator(pay + 'form button[type=submit]').click(); p.wait_for_selector(pay + 'form dl')
                            return go
                        look('order: money to record', '/admin/orders/' + UNSETTLED, pay + 'form')
                        look('order: part payment refused', '/admin/orders/' + UNSETTLED, pay + 'form', partly(False))
                        look('order: settlement asked about', '/admin/orders/' + UNSETTLED, pay + 'form', partly(True))
                        look('order: money recorded', '/admin/orders/' + SETTLED, pay + 'ul li')
                        look('finance', '/admin/finance', 'main ul li a')
                        look('finance, none found', '/admin/finance?q=zzzzzz', 'main h1', lambda: p.wait_for_selector('main [aria-live]'))
                        look('finance: an account', '/admin/finance/' + DEBTOR, 'main section[aria-labelledby=account-payments] ul li')
                        acts = 'main section[aria-labelledby=account-actions] '
                        # The actions in the order the account shows them: a payment, an adjustment, a debt from before.
                        def acting(name, fill=None, ask=False):
                            def go():
                                p.locator(acts + 'button').nth(name).click(); p.wait_for_selector(acts + 'form')
                                if fill is not None:
                                    p.locator(acts + 'form input[inputmode=numeric]').fill(fill); p.locator(acts + 'form input:not([inputmode]):not([type=datetime-local])').last.fill(LONG)
                                if fill is not None or ask is None: p.locator(acts + 'form button[type=submit]').click()
                                if ask: p.wait_for_selector(acts + 'form dl')
                            return go
                        look('finance: a payment to take', '/admin/finance/' + DEBTOR, acts + 'button', acting(0))
                        look('finance: a payment refused', '/admin/finance/' + DEBTOR, acts + 'button', acting(0, ask=None))
                        look('finance: a payment asked about', '/admin/finance/' + DEBTOR, acts + 'button', acting(0, '1 000', True))
                        look('finance: an adjustment', '/admin/finance/' + DEBTOR, acts + 'button', acting(1))
                        look('finance: an adjustment asked about', '/admin/finance/' + DEBTOR, acts + 'button', acting(1, '1 000', True))
                        look('finance: a debt from before', '/admin/finance/' + DEBTOR, acts + 'button', acting(2))
                        pays = 'main section[aria-labelledby=account-payments] '
                        def correcting(ask):
                            def go():
                                p.locator(pays + 'ul li button').first.click(); p.wait_for_selector(pays + 'form')
                                if ask:
                                    p.locator(pays + 'form input[inputmode=numeric]').fill('900'); p.locator(pays + 'form input:not([inputmode]):not([type=datetime-local])').last.fill(LONG)
                                    p.locator(pays + 'form button[type=submit]').click(); p.wait_for_selector(pays + 'form dl')
                            return go
                        look('finance: a payment to correct', '/admin/finance/' + DEBTOR, pays + 'ul li button', correcting(False))
                        look('finance: a correction asked about', '/admin/finance/' + DEBTOR, pays + 'ul li button', correcting(True))
                        look('order: a payment to correct', '/admin/orders/' + SETTLED, pay + 'ul li button', lambda: (p.locator(pay + 'ul li button').first.click(), p.wait_for_selector(pay + 'ul li form')))
                        look('packing sheet', '/admin/orders/%s/print' % SHEET, 'main article')
                        def file(name, then):
                            def go(): p.locator('main input[type=file]').set_input_files(str(lib.REPOSITORY / 'tools/checks/import-files' / name)); p.wait_for_selector(then)
                            return go
                        look('import', '/admin/products/import', 'main h1')
                        look('import: file refused', '/admin/products/import', 'main h1', file('wrong.csv', 'main [role=alert]'))
                        look('import: rows to correct', '/admin/products/import', 'main h1', file('bad.csv', '#import-rows'))
                        look('import: ready to save', '/admin/products/import', 'main h1', file('good.csv', '#import-rows'))
                        prices = '/admin/accounts/%s/prices' % CUSTOMER
                        def named(act=None):
                            # As if reached from the accounts list: the customer's (long) name and the warning with it.
                            def go():
                                p.evaluate(WHO); p.reload(); p.wait_for_selector('main ul li button'); p.wait_for_timeout(300)
                                if act: act()
                            return go
                        def typed(value):
                            p.locator('main input[inputmode=numeric]').fill(value); p.locator('main form button[type=submit]').last.click()
                        def new_price(pick):
                            def go():
                                p.locator('main button').first.click(); p.fill('#new-price-search', 'SAMPLE'); p.keyboard.press('Enter'); p.wait_for_selector('main section button:has(span span)')
                                if pick: p.locator('main section button:has(span span)').first.click(); typed('x')
                            return go
                        look('prices', prices, 'main ul li button', named())
                        look('prices: one unfolded', prices, 'main ul li button', named(first))
                        look('prices: change refused', prices, 'main ul li button', named(lambda: (then(CHANGE_PRICE[lang])(), typed('x'))))
                        look('prices: withdrawal asked', prices, 'main ul li button', named(then(WITHDRAW[lang])))
                        look('prices: products found', prices, 'main ul li button', named(new_price(False)))
                        look('prices: new price refused', prices, 'main ul li button', named(new_price(True)))
                        profile = '/admin/accounts/%s/profile' % CUSTOMER
                        def number(typed, send):
                            def go():
                                p.fill('#profile-phone', typed); p.fill('#profile-name', 'Aziz Karimov nomidagi juda uzun nomli ulgurji savdo do‘koni MChJ')
                                if send: p.fill('#profile-reason', 'x'); p.locator('main label:has(input[name=confirmed])').click(); p.locator('main form button[type=submit]').click(); p.wait_for_selector('#profile-phone-problem')
                            return go
                        look('profile', profile, '#profile-name')
                        look('profile: a new number', profile, '#profile-name', number('93 555 00 11', False))
                        look('profile: no number', profile, '#profile-name', number('12345', True))
                    else:
                        look('sign-in', '/admin/login', 'main form')
                    if errs: found.append(('errors', {'wide': False, 'past': errs, 'small': [], 'clipped': []}))
                    c.close()
                issues = [(n, {k: v for k, v in f.items() if v}) for n, f in found if f['wide'] or f['past'] or f['small'] or f['clipped']]; bad += len(issues); seen += len(found)
                print(w, lang, theme, 'OK' if not issues else issues, flush=True)
        b.close()
finally:
    no_prices()
print('screens looked at:', seen, '· with a problem:', bad)
