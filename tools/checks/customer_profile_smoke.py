"""A customer's profile over real HTTP on the packaged application (throwaway database)."""
import json, sys, subprocess, os, random, collections, concurrent.futures as cf
import lib
Client = lib.Api
sql = lib.sql
sql('delete from auth_rate_limit_buckets')
PW = lib.ADMIN_PASSWORD
A='/api/admin/accounts'
bad=[]
def check(name, cond, extra=''):
    print(('ok   ' if cond else 'FAIL ')+name, extra if not cond else '', flush=True); (None if cond else bad.append(name))
def why(r): return r[1]['error']['code'] if r[0]>=400 else 'ok'
def tally(rs): return dict(collections.Counter('%d %s'%(r[0],why(r)) for r in rs))
def phone(): return '9%08d'%random.randrange(10**8)
before=sql("select (select count(*) from users)||'/'||(select count(*) from customers)||'/'||(select count(*) from customer_price_overrides)")
admin=Client(); print('admin signs in', admin.login('ADMIN',lib.ADMIN_LOGIN,PW)[0])
made=[]   # user ids of the accounts this run creates
def customer(name):
    p=phone(); st,r=admin.call('POST',A,{"role":"CUSTOMER","displayName":name,"phone":p}); assert st==201,(st,r)
    made.append(r['account']['id']); return r['account'], '+998'+p, r['temporaryPassword']
def P(cid): return '/api/admin/customers/%s/profile'%cid
def change(cid, version, name, ph, who=None, reason='Smoke'): return (who or admin).call('PATCH',P(cid),{"expectedVersion":version,"displayName":name,"phone":ph,"reason":reason,"confirmed":True})
def stored(cid): return sql("select c.display_name||'|'||c.profile_version||'|'||u.phone||'|'||u.credential_version from customers c join users u on u.id=c.user_id where c.id='%s'"%cid)
def audit(cid): return int(sql("select count(*) from audit_log where action='CUSTOMER_PROFILE_UPDATED' and entity_id='%s'"%cid))
try:
    a, ph, temp = customer('Profil sinovi'); cid=a['customerId']
    st,r=admin.call('GET',P(cid)); check('read', st==200 and r=={"item":{"customerId":cid,"userId":a['id'],"displayName":"Profil sinovi","phone":ph,"version":1}}, str(r))
    check('read by the account id finds nothing', why(admin.call('GET',P(a['id'])))=='NOT_FOUND')
    check('read with a query is refused', why(admin.call('GET',P(cid)+'?x=1'))=='INVALID_REQUEST')
    guest=Client(); check('a guest is asked to sign in', guest.call('GET',P(cid))[0]==401)
    cust=Client(); check('the customer signs in', cust.login('CUSTOMER',ph,temp)[0]==200)
    check('the customer is kept out', why(cust.call('GET',P(cid))) in ('FORBIDDEN','PASSWORD_CHANGE_REQUIRED'), why(cust.call('GET',P(cid))))
    nocsrf=Client(); nocsrf.cookies=dict(admin.cookies); check('a change without the CSRF token', why(change(cid,1,'X',ph,nocsrf))=='CSRF_INVALID')
    r=change(cid,1,'  Profil sinovi 2 ',ph); check('a new name', r[0]==200 and r[1]['item']['displayName']=='Profil sinovi 2' and r[1]['item']['version']==2 and stored(cid)=='Profil sinovi 2|2|%s|1'%ph, str(r)+stored(cid))
    check('the customer is still signed in', cust.call('GET','/api/auth/session')[0]==200)
    check('a stale version', why(change(cid,1,'Yana',ph))=='CUSTOMER_PROFILE_STALE')
    check('nothing to change', why(change(cid,2,'Profil sinovi 2',ph[4:6]+' '+ph[6:]))=='CUSTOMER_PROFILE_UNCHANGED')
    check('not a phone number', why(change(cid,2,'Profil sinovi 2','12345'))=='INVALID_PHONE')
    check('a body with one field too many', why(admin.call('PATCH',P(cid),{"expectedVersion":2,"displayName":"A","phone":ph,"reason":"r","confirmed":True,"x":1}))=='INVALID_REQUEST')
    new=phone(); r=change(cid,2,'Profil sinovi 2',new); check('a new phone number', r[0]==200 and r[1]['item']['phone']=='+998'+new and stored(cid)=='Profil sinovi 2|3|+998%s|2'%new, str(r)+stored(cid))
    check('the customer is signed out', cust.call('GET','/api/auth/session')[0]==401)
    again=Client(); check('and signs in with the new number, not the old', again.login('CUSTOMER','+998'+new,temp)[0]==200 and Client().login('CUSTOMER',ph,temp)[0]==401)
    check('each change left one audit line', audit(cid)==2, str(audit(cid)))
    # a phone number another account has
    b, phb, _ = customer('Profil sinovi B'); was=stored(cid); lines=audit(cid)
    r=change(cid,3,'Profil sinovi 2',phb); check('a phone number another account has', r[0]==409 and why(r)=='ACCOUNT_CONFLICT' and r[1]['error']['message']=='The phone number is already assigned to an account', str(r))
    check('and nothing of that change is kept', stored(cid)==was and audit(cid)==lines and again.call('GET','/api/auth/session')[0]==200, stored(cid))
    # the same change six times at once, on one version
    with cf.ThreadPoolExecutor(6) as ex: rs=list(ex.map(lambda i: change(cid,3,'Bir vaqtda %d'%i,'+998'+new), range(6)))
    t=tally(rs); print('   6 changes of the name on one version at once:', t)
    check('exactly one is made', sum(1 for r in rs if r[0]==200)==1 and all(r[0] in (200,409) for r in rs) and stored(cid).split('|')[1]=='4' and audit(cid)==lines+1, str(t)+stored(cid))
    # six different customers asked for one free phone number at once
    others=[customer('Profil sinovi %d'%i)[0]['customerId'] for i in range(6)]; free=phone()
    with cf.ThreadPoolExecutor(6) as ex: rs=list(ex.map(lambda c: change(c,1,'Bitta raqam','+998'+free), others))
    t=tally(rs); print('   6 customers given one phone number at once:', t)
    have=int(sql("select count(*) from users where phone='+998%s'"%free))
    check('exactly one gets it', sum(1 for r in rs if r[0]==200)==1 and have==1 and all(r[0] in (200,409) for r in rs), str(t))
    # a change and twenty reads at once
    was=stored(cid).split('|')[0]
    with cf.ThreadPoolExecutor(21) as ex:
        reads=[ex.submit(admin.call,'GET',P(cid)) for _ in range(20)]; w=ex.submit(change,cid,4,'Oxirgi nom','+998'+new)
        rr=[f.result() for f in reads]; wr=w.result()
    seen=collections.Counter((r[1]['item']['displayName'],r[1]['item']['version']) if r[0]==200 else (r[0],why(r)) for r in rr)
    print('   20 reads beside one change:', dict(seen))
    check('reads beside a change all answer, each with the profile before or after it', wr[0]==200 and set(seen)<={(was,4),('Oxirgi nom',5)}, str(wr[0]))
finally:
    # An account that signed in is named in the audit log, which is append-only: it stays.
    kept=0
    for uid in made:
        if sql("select count(*) from audit_log where actor_id='%s'"%uid)!='0': kept+=1; continue
        sql("begin; delete from auth_sessions where user_id='%s'; delete from customers where user_id='%s'; delete from users where id='%s'; commit;"%(uid,uid,uid))
    print('accounts made:', len(made), '| removed:', len(made)-kept, '| kept because the audit log names them:', kept)
    after=sql("select (select count(*) from users)||'/'||(select count(*) from customers)||'/'||(select count(*) from customer_price_overrides)")
    print('users/customers/personal prices before', before, 'after', after)
if lib.errors_logged() is not None: check('nothing logged as an error by the application', lib.errors_logged()==0, str(lib.errors_logged()))
print('FAILED: %s'%bad if bad else 'all checks passed'); sys.exit(1 if bad else 0)
