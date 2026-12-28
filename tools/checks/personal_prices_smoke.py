"""Personal prices over real HTTP on the packaged application (throwaway database)."""
import json, sys, subprocess, os, random, collections, concurrent.futures as cf
import lib
Client = lib.Api
sql = lib.sql
sql('delete from auth_rate_limit_buckets')
PW = lib.ADMIN_PASSWORD
tag='%05d'%random.randrange(10**5); P='/api/admin/products'; C='/api/admin/categories'
admin=Client(); print('admin signs in', admin.login('ADMIN',lib.ADMIN_LOGIN,PW)[0])
customer=sql("select c.id from customers c join users u on u.id=c.user_id where u.role='CUSTOMER' order by c.created_at limit 1")
before=sql("select (select count(*) from products)||'/'||(select count(*) from categories)||'/'||(select count(*) from customer_price_overrides)")
O='/api/admin/customers/%s/price-overrides'%customer
cat=None; ids=[]
def product(sku, a):
    b={"sku":sku,"barcode":None,"categoryId":cat,"nameRu":"Товар","nameUz":"Narx sinovi "+sku,"descriptionRu":None,"descriptionUz":None,"active":False,
       "packType":"A" if a else "B","piecesPerBox":720 if a else 60,"blocksPerBox":12 if a else None,"piecesPerBlock":60 if a else None,
       "prices":{"retail":{"BOX":"190000","BLOCK":"16000"} if a else {"BOX":"16000"},"wholesale":{"BOX":"180000","BLOCK":"15000"} if a else {"BOX":"15000"}}}
    st,r=admin.call('POST',P,b); assert st==201,(st,r); ids.append(r['item']['id']); return r['item']['id']
def put(pid, unit, price, version, who=None): return (who or admin).call('PUT','%s/%s/%s'%(O,pid,unit),{"priceUzs":str(price),"version":version})
def delete(pid, unit, version): return admin.call('DELETE','%s/%s/%s'%(O,pid,unit),{"version":version})
def why(r): return r[1]['error']['code'] if r[0]>=400 else 'ok'
def tally(rs): return dict(collections.Counter('%d %s'%(r[0],why(r)) for r in rs))
bad=[]
def check(name, cond, extra=''):
    print(('ok   ' if cond else 'FAIL ')+name, extra if not cond else ''); (None if cond else bad.append(name))
try:
    st,c=admin.call('POST',C,{"nameRu":"Нарх "+tag,"nameUz":"Narx "+tag,"sortOrder":960,"active":False}); cat=c['item']['id']
    bar=product('PRC-%s-A'%tag, True); wafers=product('PRC-%s-B'%tag, False)
    st,l=admin.call('GET',O); n0=len(l['items']); check('list', st==200)
    r=put(bar,'BLOCK',14500,None); check('first agreement', r[0]==200 and r[1]['item']['version']==1 and r[1]['item']['priceUzs']=='14500' and r[1]['item']['customerId']==customer, str(r))
    r=put(bar,'BLOCK',14000,1); check('change on its version', r[0]==200 and r[1]['item']['version']==2, str(r))
    check('change on a stale version', put(bar,'BLOCK',13000,1)[0]==409 and why(put(bar,'BLOCK',13000,1))=='VERSION_CONFLICT')
    check('a package the product has no price for', why(put(bar,'PIECE',300,None))=='UNSUPPORTED_UNIT' and why(put(wafers,'BLOCK',300,None))=='UNSUPPORTED_UNIT')
    check('a price that leaves no piece price', why(put(wafers,'BOX',29,None))=='INVALID_MONEY' and put(wafers,'BOX',30,None)[0]==200)
    check('unknown customer and product', why(admin.call('GET','/api/admin/customers/%s/price-overrides'%ids[0]))=='NOT_FOUND' and why(put(customer,'BOX',100,None))=='NOT_FOUND')
    st,l=admin.call('GET',O); mine=[(i['productId'],i['unit'],i['priceUzs'],i['version']) for i in l['items'] if i['productId'] in ids]
    check('the list shows them', sorted(mine)==sorted([(bar,'BLOCK','14000',2),(wafers,'BOX','30',1)]), str(mine))
    guest=Client(); check('a guest is asked to sign in', guest.call('GET',O)[0]==401)
    nocsrf=Client(); nocsrf.cookies=dict(admin.cookies); check('a change without the CSRF token', why(put(bar,'BOX',1,None,nocsrf))=='CSRF_INVALID')
    check('withdraw', delete(wafers,'BOX',1)[0]==200 and why(delete(wafers,'BOX',1))=='NOT_FOUND' and why(delete(bar,'BLOCK',1))=='VERSION_CONFLICT')
    # the same thing asked six times at once
    with cf.ThreadPoolExecutor(6) as ex: rs=list(ex.map(lambda _: put(wafers,'BOX',14000,None), range(6)))
    t=tally(rs); print('   6 first agreements at once:', t); check('exactly one first agreement is stored', sum(1 for r in rs if r[0]==200)==1 and all(r[0] in (200,409) for r in rs) and sql("select count(*) from customer_price_overrides where product_id='%s'"%wafers)=='1', str(t))
    with cf.ThreadPoolExecutor(6) as ex: rs=list(ex.map(lambda i: put(wafers,'BOX',13000+i,1), range(6)))
    t=tally(rs); print('   6 changes on one version at once:', t); check('exactly one change is made', sum(1 for r in rs if r[0]==200)==1 and all(r[0] in (200,409) for r in rs) and sql("select version from customer_price_overrides where product_id='%s'"%wafers)=='2', str(t))
    with cf.ThreadPoolExecutor(6) as ex: rs=list(ex.map(lambda _: delete(wafers,'BOX',2), range(6)))
    t=tally(rs); print('   6 withdrawals at once:', t); check('exactly one withdrawal', sum(1 for r in rs if r[0]==200)==1 and all(r[0] in (200,404,409) for r in rs), str(t))
    audit=sql("select string_agg(action||':'||n, ' ' order by action) from (select action, count(*) n from audit_log where entity_type='CATALOG' and action like 'CATALOG_OVERRIDE%%' and created_at > now() - interval '5 minutes' group by action) x")
    print('   audit lines of this run so far:', audit)
    # a price agreed and the product's box growing at the same moment, many times over
    outcomes=collections.Counter(); broken=0; ROUNDS=40
    def item(): st,r=admin.call('GET',P+'/'+wafers); return r['item']
    def grow(pieces):
        it=item(); body={k:v for k,v in it.items() if k not in ('id','imageUrl','createdAt','updatedAt')}; body['piecesPerBox']=pieces
        return admin.call('PATCH',P+'/'+wafers,body)
    for n in range(ROUNDS):
        cur=sql("select version from customer_price_overrides where product_id='%s' and unit='BOX'"%wafers)
        if cur: assert delete(wafers,'BOX',int(cur))[0]==200
        if item()['piecesPerBox']!=60: assert grow(60)[0]==200
        with cf.ThreadPoolExecutor(2) as ex:
            a=ex.submit(put, wafers,'BOX',30,None); g=ex.submit(grow, 100); ra=a.result(); rg=g.result()
        outcomes['price %d %s | box %d %s'%(ra[0],why(ra),rg[0],why(rg))]+=1
        if sql("select count(*) from customer_price_overrides o join products p on p.id=o.product_id where p.id='%s' and o.unit='BOX' and o.special_price_uzs*2 < p.pieces_per_box"%wafers)!='0': broken+=1
        if ra[0]>=500 or rg[0]>=500: bad.append('a 5xx in round %d'%n)
    print('   %d rounds of a price of 30 against a box growing to 100 pieces:'%ROUNDS)
    for k,v in sorted(outcomes.items(), key=lambda kv:-kv[1]): print('      %2d × %s'%(v,k))
    check('never a price that leaves no piece price', broken==0, str(broken))
    check('never both at once', not any(k.startswith('price 200') and 'box 200' in k for k in outcomes), str(dict(outcomes)))
    errors=lib.errors_logged()
    if errors is not None: check('nothing logged as an error by the application', errors==0, str(errors))
finally:
    if ids:
        inlist=','.join("'%s'"%i for i in ids)
        sql("begin; delete from customer_price_overrides where product_id in (%s); delete from product_prices where product_id in (%s); delete from products where id in (%s); commit;"%(inlist,inlist,inlist))
    if cat: sql("delete from categories where id='%s'"%cat)
    print('left as it was:', before, '→', sql("select (select count(*) from products)||'/'||(select count(*) from categories)||'/'||(select count(*) from customer_price_overrides)"))
print('\nFAILED: %s'%bad if bad else '\nall checks passed'); sys.exit(1 if bad else 0)
