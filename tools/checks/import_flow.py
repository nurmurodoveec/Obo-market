"""The import screen against the real API (Java + PostgreSQL, throwaway database), in Chromium."""
import os, subprocess, sys, io, csv, re, tempfile, time
import lib
import openpyxl
from playwright.sync_api import sync_playwright
BASE = lib.APP; F = str(lib.REPOSITORY / 'tools/checks/import-files'); OUT = lib.pictures(); MADE = tempfile.mkdtemp(prefix='obo-import-')
PW = lib.ADMIN_PASSWORD
sql = lib.sql
tally = lib.Tally(); check = tally.check
def cleanup():
    sql("begin; delete from product_prices where product_id in (select id from products where sku like 'IMP-UI-%'); delete from products where sku like 'IMP-UI-%'; commit;")
cleanup(); sql('delete from auth_rate_limit_buckets')
cat = sql("select id from categories order by sort_order limit 1")
COLS = ['sku','name_uz','name_ru','name_uzc','name_en','category_id','pack_type','pieces_per_box','blocks_per_box','pieces_per_block','retail_box_price_uzs','retail_block_price_uzs','wholesale_box_price_uzs','wholesale_block_price_uzs','barcode']
wb = openpyxl.Workbook(); ws = wb.active; ws.append(COLS)
for n in range(100, 260): ws.append(['IMP-UI-%04d' % n, 'Import mahsulot %d' % n, None, None, None, cat, 'B', 60, None, None, 16000 + n, None, 15000, None, None])
wb.save(MADE + '/many.xlsx')
before = sql("select count(*) from products"); v0 = int(sql("select version from products where sku='SAMPLE-A01'"))
try:
    with sync_playwright() as pw:
        b = lib.launch(pw)
        c = b.new_context(viewport={'width': 390, 'height': 844}, accept_downloads=True, device_scale_factor=2)
        c.add_init_script("try{if(!localStorage.getItem('obo:language:v1'))localStorage.setItem('obo:language:v1','uz')}catch(e){}")
        p = c.new_page(); errs = []; sent = []
        p.on('pageerror', lambda e: errs.append(str(e)[:200])); p.on('console', lambda m: m.type == 'error' and errs.append(m.text[:200]))
        p.on('request', lambda r: '/import/' in r.url and sent.append((r.method, r.url.split('/api')[1], r.post_data or '')))
        p.goto(BASE + '/admin/login'); p.get_by_role('radio', name='Administrator', exact=True).check(); p.fill('#auth-login', lib.ADMIN_LOGIN); p.fill('#auth-password', PW); p.locator('main form button[type=submit]').click(); p.wait_for_url(BASE + '/admin')
        p.goto(BASE + '/admin/products?active=true'); p.get_by_role('link', name='Fayldan import').click(); p.get_by_role('heading', name='Mahsulotlarni import qilish').wait_for()
        check('reached from the list, and leads back to it as it was', p.get_by_role('link', name='Mahsulotlar', exact=True).get_attribute('href') == '/admin/products?active=true')
        pick = lambda name: p.locator('main input[type=file]').set_input_files((MADE if name == 'many.xlsx' else F) + '/' + name)
        with p.expect_download() as d: p.get_by_role('link', name='Andozani yuklab olish (CSV)').click()
        path = d.value.path(); body = open(path, 'rb').read()
        check('the template downloads under its own name, ready for a spreadsheet', d.value.suggested_filename == 'obo-products-template.csv' and body[:3] == b'\xef\xbb\xbf' and body[3:].decode().startswith('sku,name_uz,name_ru'), d.value.suggested_filename)
        pick('notes.txt'); p.get_by_role('alert').wait_for()
        check('another kind of file is refused in the browser, unsent', 'Faqat .csv yoki .xlsx' in p.get_by_role('alert').inner_text() and not [s for s in sent if s[0] == 'POST'])
        pick('wrong.csv'); p.get_by_text('Faylni import qilib bo‘lmaydi').wait_for()
        check('a file with other columns is refused whole, in words', p.get_by_label('Fayl tanlash').is_enabled())
        pick('bad.csv'); p.get_by_role('heading', name='Tuzatish kerak').wait_for()
        nums = p.evaluate("[...document.querySelectorAll('main dl dd')].map(e => e.textContent)")
        rows = p.evaluate("[...document.querySelector('#import-rows').nextElementSibling.children].map(li => li.innerText.replace(/\\s+/g, ' '))")
        check('a file with wrong rows: the three numbers', nums == ['2', '1', '3'], str(nums))
        check('only the rows to correct, with their line in the file', [r.split(' ')[0] for r in rows] == ['5-qator', '6-qator', '7-qator'], str(rows))
        check('each says the column and what is wrong', 'retail_box_price_uzs: formulaga o‘xshash' in rows[0] and 'category_id: bunday kategoriya yo‘q' in rows[1] and 'sku: bu SKU faylda takrorlangan' in rows[2], str(rows))
        check('nothing can be saved, and nothing was', p.get_by_role('button', name=re.compile('saqlash')).count() == 0 and sql("select count(*) from products") == before)
        p.screenshot(path=OUT + '/obo-admin-import-xato.png')
        sent_name = [s[2] for s in sent if s[1].endswith('/preview')][-1]
        check('the name of the file on the device is not sent', '"filename":"import.csv"' in sent_name and 'bad.csv' not in sent_name)
        pick('good.csv'); p.get_by_role('heading', name='Nima saqlanadi').wait_for()
        ready = p.get_by_text('Hamma qator to‘g‘ri').inner_text(); until = re.search(r'(\d\d):(\d\d)', ready)
        now = time.gmtime(time.time() + 5 * 3600); left = (int(until[1]) * 60 + int(until[2]) - now.tm_hour * 60 - now.tm_min) % 1440
        check('a good file: fifteen minutes to save it, by the shop\'s clock', 13 <= left <= 15, f'{ready} / {left}')
        rows = p.evaluate("[...document.querySelector('#import-rows').nextElementSibling.children].map(li => li.innerText.replace(/\\s+/g, ' '))")
        check('every row with what will happen to it', rows == ['2-qator SAMPLE-A01 O‘zgaradi Sutli shokolad batoncha 40 g', '3-qator IMP-UI-001 Yangi Import vafli 1', '4-qator IMP-UI-002 Yangi Import shokolad 2'], str(rows))
        bar = p.evaluate("[...document.querySelectorAll('[data-stacked] > *')].map(e => { const r = e.getBoundingClientRect(); return [Math.round(r.width), Math.round(r.height), Math.round(r.bottom)] })")
        check('the two actions are full-width, one under the other, within the screen', len(bar) == 2 and all(w > 340 and h >= 50 and bottom <= 844 for w, h, bottom in bar) and bar[0][2] < bar[1][2], str(bar))
        p.screenshot(path=OUT + '/obo-admin-import-korik.png')
        check('still nothing saved before the tap', sql("select count(*) from products") == before)
        p.get_by_role('button', name='3 ta mahsulotni saqlash').click(); st = p.get_by_role('status'); st.wait_for()
        check('saved, and said so', st.inner_text() == 'Import qilindi. Yangi: 2, o‘zgardi: 1.', st.inner_text())
        made = sql("select string_agg(sku||':'||active||':'||version, ' ' order by sku) from products where sku like 'IMP-UI-%'")
        check('the catalog has exactly that', made == 'IMP-UI-001:true:1 IMP-UI-002:true:1' and int(sql("select version from products where sku='SAMPLE-A01'")) == v0 + 1, made)
        p.screenshot(path=OUT + '/obo-admin-import-tayyor.png')
        # the same file again: everything is a change now; someone changes a product before it is saved
        p.get_by_role('button', name='Yana fayl import qilish').click(); p.get_by_label('Fayl tanlash').wait_for(state='attached')
        pick('good.csv'); p.get_by_role('heading', name='Nima saqlanadi').wait_for()
        nums = p.evaluate("[...document.querySelectorAll('main dl dd')].map(e => e.textContent)"); check('imported again, the same file changes three and adds none', nums == ['0', '3', '0'], str(nums))
        sql("update products set version = version + 1 where sku = 'IMP-UI-001'")
        p.get_by_role('button', name='3 ta mahsulotni saqlash').click(); p.get_by_role('alert').wait_for()
        check('a product changed meanwhile: refused, nothing saved, the same file offered again', 'Ko‘rikdan keyin mahsulotlar o‘zgargan' in p.get_by_role('alert').inner_text() and sql("select version from products where sku='IMP-UI-002'") == '1' and p.get_by_role('button', name='Faylni qayta tekshirish').is_visible())
        p.get_by_role('button', name='Faylni qayta tekshirish').click(); p.get_by_role('button', name='3 ta mahsulotni saqlash').click(); p.get_by_role('status').wait_for()
        check('reviewed again and saved on what is true now', p.get_by_role('status').inner_text() == 'Import qilindi. Yangi: 0, o‘zgardi: 3.' and sql("select string_agg(version::text, ',' order by sku) from products where sku in ('IMP-UI-001','IMP-UI-002')") == '3,2')
        # a workbook of 160 products
        p.get_by_role('button', name='Yana fayl import qilish').click(); p.get_by_label('Fayl tanlash').wait_for(state='attached')
        t = time.time(); pick('many.xlsx'); p.get_by_role('heading', name='Nima saqlanadi').wait_for(); took = time.time() - t
        shown = p.locator('#import-rows + ul > li').count(); more = p.get_by_role('button', name='Yana 50 ta qatorni ko‘rsatish')
        check('a workbook of 160 rows: fifty shown, the rest on request', shown == 50 and more.is_visible() and took < 5, f'{shown} {took:.1f}s')
        more.click(); more.click(); p.get_by_role('button', name='Yana 10 ta qatorni ko‘rsatish').click()
        check('all of them, then no more to ask for', p.locator('#import-rows + ul > li').count() == 160 and p.get_by_role('button', name=re.compile('qatorni ko‘rsatish')).count() == 0)
        p.get_by_role('button', name='160 ta mahsulotni saqlash').click(); p.get_by_role('status').wait_for()
        check('160 products saved in one go', p.get_by_role('status').inner_text() == 'Import qilindi. Yangi: 160, o‘zgardi: 0.' and sql("select count(*) from products where sku like 'IMP-UI-0%' and sku >= 'IMP-UI-0100'") == '160')
        p.get_by_role('link', name='Mahsulotlar', exact=True).last.click(); p.wait_for_url('**/admin/products?active=true')
        want = 'Mahsulotlar: %d' % int(sql("select count(*) from products where active"))
        try: p.get_by_text(want, exact=True).wait_for(timeout=5000); seen = want
        except Exception: seen = p.get_by_text(re.compile('^Mahsulotlar: ')).inner_text()
        check('back at the list, which shows them once it has read the catalog again', seen == want, seen + ' / ' + want)
        check('no browser errors but the refused files', not [e for e in errs if '400' not in e and '401' not in e and '409' not in e], str(errs))
        c.close(); b.close()
finally:
    cleanup(); print('left in the catalog:', sql("select count(*) from products"), 'of', before, '| IMP products:', sql("select count(*) from products where sku like 'IMP-UI-%'"))
tally.finish()
