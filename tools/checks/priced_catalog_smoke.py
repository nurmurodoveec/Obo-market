"""The catalog at the viewer's prices over real HTTP on the packaged application (throwaway
database): a personal price the administrator agrees is what that customer, and nobody else, then
sees in the catalog and pays in the cart."""
import sys, random, collections, concurrent.futures as cf
import lib
Client = lib.Api
sql = lib.sql
lib.forget_sign_in_attempts()
tag = '%05d' % random.randrange(10**5)
P = '/api/admin/products'; C = '/api/admin/categories'; A = '/api/admin/accounts'; K = '/api/catalog/products'
bad = []
def check(name, cond, extra=''):
    print(('ok   ' if cond else 'FAIL ') + name, extra if not cond else '', flush=True); (None if cond else bad.append(name))
def why(r): return r[1]['error']['code'] if r[0] >= 400 else 'ok'
def prices(r): return {p['unit']: p['priceUzs'] for p in r[1]['item']['pricing']['prices']} if r[0] == 200 else why(r)
counts = "select (select count(*) from products)||'/'||(select count(*) from categories)||'/'||(select count(*) from customer_price_overrides)||'/'||(select count(*) from users)"
before = sql(counts)
admin = lib.administrator()
cat = None; ids = []; made = []
def product(sku, a):
    b = {"sku": sku, "barcode": None, "categoryId": cat, "nameRu": "Товар " + sku, "nameUz": "Narx sinovi " + sku, "descriptionRu": None, "descriptionUz": None, "active": True,
         "packType": "A" if a else "B", "piecesPerBox": 720 if a else 60, "blocksPerBox": 12 if a else None, "piecesPerBlock": 60 if a else None,
         "prices": {"retail": {"BOX": "190000", "BLOCK": "16000"} if a else {"BOX": "16000"}, "wholesale": {"BOX": "180000", "BLOCK": "15000"} if a else {"BOX": "15000"}}}
    st, r = admin.call('POST', P, b); assert st == 201, (st, r); ids.append(r['item']['id']); return r['item']['id']
def customer(name):
    """A customer the administrator made (approved for wholesale prices), signed in."""
    phone = '9%08d' % random.randrange(10**8)
    st, r = admin.call('POST', A, {"role": "CUSTOMER", "displayName": name, "phone": phone}); assert st == 201, (st, r)
    made.append(r['account']['id'])
    client = Client(); st, s = client.login('CUSTOMER', '+998' + phone, r['temporaryPassword']); assert st == 200, (st, s)
    return client, r['account'], r['temporaryPassword']
def settle(client, temporary):
    new = 'Sinov-%s-%d-Parol' % (tag, random.randrange(10**6))
    st, s = client.call('POST', '/api/auth/change-password', {"currentPassword": temporary, "newPassword": new}); assert st == 200, (st, s)
    client.csrf = s['csrfToken']
def override(account, pid, unit, price, version=None):
    return admin.call('PUT', '/api/admin/customers/%s/price-overrides/%s/%s' % (account['customerId'], pid, unit), {"priceUzs": str(price), "version": version})
try:
    st, c = admin.call('POST', C, {"nameRu": "Нарх " + tag, "nameUz": "Narx " + tag, "sortOrder": 961, "active": True}); assert st == 201, (st, c); cat = c['item']['id']
    bar = product('PCT-%s-A' % tag, True); wafers = product('PCT-%s-B' % tag, False)
    guest = Client()
    RETAIL = {'BOX': '190000', 'BLOCK': '16000'}; WHOLESALE = {'BOX': '180000', 'BLOCK': '15000'}
    check('a guest sees retail prices', prices(guest.call('GET', K + '/' + bar)) == RETAIL)
    check('the administrator sees retail prices', prices(admin.call('GET', K + '/' + bar)) == RETAIL)

    first, account, temporary = customer('Narx sinovi ' + tag)
    check('before changing a temporary password nothing is shown', why(first.call('GET', K + '/' + bar)) == 'PASSWORD_CHANGE_REQUIRED')
    settle(first, temporary)
    check('an approved customer sees wholesale prices', prices(first.call('GET', K + '/' + bar)) == WHOLESALE, str(first.call('GET', K + '/' + bar)))
    second, other, temporary = customer('Boshqa mijoz ' + tag); settle(second, temporary)

    r = override(account, bar, 'BLOCK', 14500); check('the administrator agrees a personal price', r[0] == 200, str(r))
    mine = first.call('GET', K + '/' + bar)
    check('that customer sees it at once, the box still wholesale', prices(mine) == {'BOX': '180000', 'BLOCK': '14500'}, str(mine))
    check('a piece is worked out from the personal block price', mine[1]['item']['pricing']['informationalPiecePriceUzs'] == '242', str(mine))
    check('another approved customer does not', prices(second.call('GET', K + '/' + bar)) == WHOLESALE)
    check('a guest does not', prices(guest.call('GET', K + '/' + bar)) == RETAIL)
    check('the public catalog shows that customer retail prices', prices(first.call('GET', '/api/products/' + bar)) == RETAIL)

    st, q = first.call('GET', '%s/%s/price?unit=BLOCK&quantity=3' % (K, bar))
    check('the price of three blocks', st == 200 and q == {"unit": "BLOCK", "currency": "UZS", "quantity": "3", "unitPriceUzs": "14500", "lineTotalUzs": "43500"}, str(q))
    check('a package it is not sold in', why(first.call('GET', '%s/%s/price?unit=PIECE&quantity=1' % (K, bar))) == 'UNSUPPORTED_UNIT')
    st, page = first.call('GET', '%s?query=PCT-%s&limit=10' % (K, tag))
    listed = {i['id']: {p['unit']: p['priceUzs'] for p in i['pricing']['prices']} for i in page['items']} if st == 200 else page
    check('the page prices each product for the customer', st == 200 and page['pagination']['total'] == 2 and listed == {bar: {'BOX': '180000', 'BLOCK': '14500'}, wafers: {'BOX': '15000', 'PIECE': '250'}}, str(listed))

    # what the catalog shows is what the cart charges
    st, ctx = first.call('GET', '/api/orders/context'); assert st == 200, (st, ctx)
    st, cart = first.call('POST', '/api/orders/quote', {"items": [{"productId": bar, "unit": "BLOCK", "quantity": 3}, {"productId": wafers, "unit": "PIECE", "quantity": 7}]})
    lines = {(i['productId'], i['unit']): (i.get('unitPriceUzs'), i.get('lineTotalUzs')) for i in cart['items']} if st == 200 else cart
    check('the cart charges what the catalog shows', st == 200 and lines == {(bar, 'BLOCK'): ('14500', '43500'), (wafers, 'PIECE'): ('250', '1750')}, str(lines))

    # the price changed while that customer reads the product, many times at once
    seen = collections.Counter()
    def read(_):
        r = first.call('GET', K + '/' + bar); return prices(r)['BLOCK'] if r[0] == 200 else '%d %s' % (r[0], why(r))
    with cf.ThreadPoolExecutor(8) as ex:
        reads = [ex.submit(read, n) for n in range(40)]
        changed = override(account, bar, 'BLOCK', 14000, 1)
        for f in reads: seen[f.result()] += 1
    print('   40 reads around a change of the price:', dict(seen))
    check('the change is made', changed[0] == 200, str(changed))
    check('every read shows the price of before or of after', set(seen) <= {'14500', '14000'}, str(dict(seen)))
    check('and afterwards the new one', prices(first.call('GET', K + '/' + bar))['BLOCK'] == '14000')

    st, r = admin.call('PATCH', '%s/%s/wholesale' % (A, other['id']), {"approved": False, "expectedApproved": True})
    check('wholesale prices are taken from the other customer', st == 200, str(r))
    after = second.call('GET', K + '/' + bar)
    check('who then sees retail prices, in the same session', prices(after) == RETAIL, str(after))

    cookies = dict(first.cookies)
    check('the customer signs out', first.call('POST', '/api/auth/logout', {})[0] == 200)
    stale = Client(); stale.cookies = cookies
    check('the cookie of a session that ended is refused, not read as a guest', why(stale.call('GET', K + '/' + bar)) == 'UNAUTHENTICATED' and why(stale.call('GET', K)) == 'UNAUTHENTICATED')
    check('the public catalog still answers it, at retail prices', prices(stale.call('GET', '/api/products/' + bar)) == RETAIL)
    errors = lib.errors_logged()
    if errors is not None: check('nothing logged as an error by the application', errors == 0, str(errors))
finally:
    if ids:
        inlist = ','.join("'%s'" % i for i in ids)
        sql("begin; delete from customer_price_overrides where product_id in (%s); delete from product_prices where product_id in (%s); delete from products where id in (%s); commit;" % (inlist, inlist, inlist))
    if cat: sql("delete from categories where id='%s'" % cat)
    kept = lib.remove_accounts(made)
    print('products/categories/personal prices/accounts:', before, '→', sql(counts), '(%d accounts that signed in stay: the audit log names them)' % kept)
print('\nFAILED: %s' % bad if bad else '\nall checks passed'); sys.exit(1 if bad else 0)
