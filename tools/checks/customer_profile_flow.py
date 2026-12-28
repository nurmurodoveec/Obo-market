"""The customer profile screen against the real API (Java + PostgreSQL, throwaway database), in Chromium."""
import os, subprocess, sys, random
import lib
from playwright.sync_api import sync_playwright
Client = lib.Api
BASE = lib.APP
PW = lib.ADMIN_PASSWORD
sql = lib.sql
tally = lib.Tally(); check = tally.check
sql('delete from auth_rate_limit_buckets')
before = sql("select (select count(*) from users)||'/'||(select count(*) from customers)")
api = Client(); assert api.login('ADMIN', lib.ADMIN_LOGIN, PW)[0] == 200
made = []; tag = '%05d' % random.randrange(10**5)
def customer(name):
    p = '9%08d' % random.randrange(10**8); st, r = api.call('POST', '/api/admin/accounts', {"role": "CUSTOMER", "displayName": name, "phone": p}); assert st == 201, (st, r)
    made.append(r['account']['id']); return r['account']
def stored(cid): return sql("select c.display_name||'|'||c.profile_version||'|'||u.phone||'|'||u.credential_version from customers c join users u on u.id=c.user_id where c.id='%s'" % cid)
def audit(cid): return sql("select coalesce(string_agg(reason||' / '||(after->>'phoneChanged'), ' ; ' order by (after->>'version')::int),'') from audit_log where action='CUSTOMER_PROFILE_UPDATED' and entity_id='%s'" % cid)
try:
    a = customer('Profil oqimi ' + tag); other = customer('Boshqa ' + tag); cid = a['customerId']; phone0 = a['phone']
    # A session of the customer's, as if they were signed in on a phone: put there by SQL, so that no sign-in is recorded.
    sql("insert into auth_sessions (token_hash, csrf_token, user_id, credential_version, created_at, last_seen_at, expires_at) values (encode(sha256('%s'::bytea),'hex'), repeat('c',43), '%s', 1, now() - interval '1 minute', now() - interval '1 minute', now() + interval '7 hours')" % (tag, a['id']))
    live = lambda: sql("select count(*) from auth_sessions where user_id='%s' and revoked_at is null" % a['id'])
    PROFILE = '%s/admin/accounts/%s/profile' % (BASE, cid)
    with sync_playwright() as pw:
        b = lib.launch(pw)
        c = b.new_context(viewport={'width': 390, 'height': 844}, device_scale_factor=2)
        c.add_init_script("try{if(!localStorage.getItem('obo:language:v1'))localStorage.setItem('obo:language:v1','uz')}catch(e){}")
        p = c.new_page(); errs = []; sent = []
        p.on('pageerror', lambda e: errs.append(str(e)[:200]))
        p.on('request', lambda r: r.url.endswith('/profile') and r.method != 'GET' and sent.append((r.method, r.post_data or '')))
        p.goto(BASE + '/admin/login'); p.get_by_role('radio', name='Administrator', exact=True).check(); p.fill('#auth-login', lib.ADMIN_LOGIN); p.fill('#auth-password', PW); p.locator('main form button[type=submit]').click(); p.wait_for_url(BASE + '/admin')
        name = p.locator('#profile-name'); phone = p.locator('#profile-phone'); saving = p.get_by_role('button', name='Saqlash', exact=True)
        def save(reason='Mijoz so‘radi'):
            p.fill('#profile-reason', reason)
            if not p.locator('input[name=confirmed]').is_checked(): p.locator('label:has(input[name=confirmed])').click()
            saving.click()
        spaced = lambda stored_phone: '+998 %s %s %s %s' % (stored_phone[4:6], stored_phone[6:9], stored_phone[9:11], stored_phone[11:13])

        p.goto(BASE + '/admin/accounts?q=' + tag); p.get_by_role('button', name='Profil oqimi ' + tag).click(); p.get_by_role('link', name='Profil', exact=True).click()
        p.wait_for_url(PROFILE); name.wait_for()
        check('reached from the customer’s row, by the profile’s id', True)
        check('shows the name and the number, spaced for reading', name.input_value() == 'Profil oqimi ' + tag and phone.input_value() == spaced(phone0), name.input_value() + ' ' + phone.input_value())
        check('leads back to the list as it was', p.get_by_role('link', name='Hisoblar', exact=True).get_attribute('href') == '/admin/accounts?q=' + tag)
        check('nothing to save until something is changed', saving.is_disabled() and p.get_by_text('Saqlash uchun ism yoki raqamni o‘zgartiring.').count() == 1)

        # a new name
        name.fill('Profil oqimi %s (yangi)' % tag)
        check('a new name alone does not warn about signing out', p.get_by_text('barcha qurilmalardan chiqariladi').count() == 0 and saving.is_enabled())
        saving.click(); p.wait_for_timeout(300)
        check('is not sent without a reason and a tick', sent == [] and stored(cid).split('|')[1] == '1', str(sent))
        save('Do‘kon nomi o‘zgardi'); p.get_by_role('status').wait_for()
        check('the new name is saved, the customer stays signed in', p.get_by_role('status').inner_text() == 'Profil saqlandi.' and stored(cid) == 'Profil oqimi %s (yangi)|2|%s|1' % (tag, phone0) and live() == '1', stored(cid) + ' live ' + live())
        check('the form starts over from what is stored', name.input_value() == 'Profil oqimi %s (yangi)' % tag and p.locator('#profile-reason').input_value() == '' and saving.is_disabled())
        p.get_by_role('link', name='Hisoblar', exact=True).click(); p.get_by_role('button', name='Profil oqimi %s (yangi)' % tag).wait_for()
        check('the list of accounts shows the new name at once', True)
        p.get_by_role('button', name='Profil oqimi %s (yangi)' % tag).click(); p.get_by_role('link', name='Profil', exact=True).click(); name.wait_for()

        # a number another account has; what is no number
        phone.fill(other['phone']); p.get_by_text('barcha qurilmalardan chiqariladi').wait_for(); save(); p.get_by_role('alert').wait_for()
        check('a number another account has is refused beside the number', p.get_by_role('alert').inner_text() == 'Bu raqam boshqa hisobga biriktirilgan.' and stored(cid).split('|')[1:] == ['2', phone0, '1'] and live() == '1', stored(cid))
        n = len(sent); phone.fill('12345'); saving.click(); p.get_by_text('O‘zbekiston raqamini yozing').wait_for()
        check('what is no phone number is refused before it is sent', len(sent) == n)

        # a new number
        new = '+9989%08d' % random.randrange(10**8); phone.fill(new[4:6] + ' ' + new[6:9] + '-' + new[9:11] + '-' + new[11:]); save('Raqam almashdi'); p.get_by_role('status').wait_for()
        check('a new number is saved in its stored form', p.get_by_role('status').inner_text() == 'Profil saqlandi. Mijoz barcha qurilmalardan chiqarildi.' and stored(cid) == 'Profil oqimi %s (yangi)|3|%s|2' % (tag, new), stored(cid))
        check('and the customer’s session is ended', live() == '0', live())
        check('the field shows the new number', phone.input_value() == spaced(new), phone.input_value())

        # changed by someone else meanwhile
        sql("update customers set display_name='SQL nomi %s', profile_version=profile_version+1 where id='%s'" % (tag, cid))
        name.fill('Brauzer nomi'); save(); p.get_by_role('alert').wait_for(); p.wait_for_function("document.querySelector('#profile-name').value.startsWith('SQL nomi')")
        check('a change made to an old version is refused, and the profile is shown as it is now', 'Profil saqlanmadi' in p.get_by_role('alert').inner_text() and stored(cid).startswith('SQL nomi %s|4|' % tag), stored(cid))
        name.fill('Brauzer nomi ' + tag); save('Ikkinchi urinish'); p.get_by_role('status').wait_for()
        check('the next attempt goes through on the version read again', stored(cid).startswith('Brauzer nomi %s|5|' % tag), stored(cid))

        # on to the prices, and the prices page by its address
        p.get_by_role('link', name='Shaxsiy narxlar', exact=True).click(); p.get_by_text('Kelishilgan narxlar: 0').wait_for()
        check('leads on to the prices, which name the customer', p.locator('main').get_by_text('Brauzer nomi ' + tag, exact=True).count() == 1 and p.get_by_role('link', name='Hisoblar', exact=True).get_attribute('href') == '/admin/accounts?q=' + tag)
        fresh = c.new_page(); fresh.goto('%s/admin/accounts/%s/prices' % (BASE, cid)); fresh.get_by_text('Kelishilgan narxlar: 0').wait_for(); fresh.locator('main').get_by_text('Brauzer nomi ' + tag, exact=True).wait_for()
        check('the prices page opened by its address in a new tab names the customer too', True)
        fresh.goto('%s/admin/accounts/%s/profile' % (BASE, a['id'])); fresh.get_by_role('alert').wait_for()
        check('an address with an account’s id instead of a profile’s finds nobody', fresh.get_by_role('alert').inner_text() == 'Bunday mijoz topilmadi.')
        fresh.goto(BASE + '/admin/accounts/not-an-id/profile'); fresh.wait_for_url(BASE + '/admin'); check('an address that is no id leads back to the workspace', True); fresh.close()

        check('the history has one line for each change made here, with its reason', audit(cid) == 'Do‘kon nomi o‘zgardi / false ; Raqam almashdi / true ; Ikkinchi urinish / false', audit(cid))
        check('no errors on the pages', errs == [], str(errs))
        b.close()
finally:
    kept = 0
    for uid in made:
        if sql("select count(*) from audit_log where actor_id='%s'" % uid) != '0': kept += 1; continue
        sql("begin; delete from auth_sessions where user_id='%s'; delete from customers where user_id='%s'; delete from users where id='%s'; commit;" % (uid, uid, uid))
    print('users/customers before', before, 'after', sql("select (select count(*) from users)||'/'||(select count(*) from customers)"), '| test accounts kept:', kept)
tally.finish()
