"""What every check here shares: where things run, the database, the API and the browser.

The checks run against a local application with a throwaway database. Nothing here may point at
production: the database is written to, test accounts are created, the rate limiter is cleared.

Settings come from the environment, with the defaults of this repository's local setup
(`docker compose up -d db`, the backend with the `local` profile, `npm run dev`):

    OBO_CHECK_APP       the frontend, as a browser opens it         http://localhost:5173
    OBO_CHECK_API       the backend                                 http://127.0.0.1:8080
    OBO_CHECK_DB        host:port/database                          127.0.0.1:5432/obo
    OBO_CHECK_DB_USER   database user                               obo
    OBO_CHECK_DB_PASSWORD                                           obo
    OBO_CHECK_OUT       where pictures are written                  tools/checks/out
    OBO_CHECK_LOG       the backend's log file, if it writes one    (not looked at when unset)
"""

import http.client
import json
import os
import pathlib
import re
import subprocess
import sys
import tempfile
import urllib.parse

REPOSITORY = pathlib.Path(__file__).resolve().parents[2]
APP = os.environ.get('OBO_CHECK_APP', 'http://localhost:5173')
API = os.environ.get('OBO_CHECK_API', 'http://127.0.0.1:8080')
DATABASE = os.environ.get('OBO_CHECK_DB', '127.0.0.1:5432/obo')
DATABASE_USER = os.environ.get('OBO_CHECK_DB_USER', 'obo')
DATABASE_PASSWORD = os.environ.get('OBO_CHECK_DB_PASSWORD', 'obo')
OUT = pathlib.Path(os.environ.get('OBO_CHECK_OUT', REPOSITORY / 'tools' / 'checks' / 'out'))

# The accounts `seed.py` makes, which the checks sign in as and work on.
ADMIN_LOGIN = 'local-owner'
SAMPLE_CUSTOMER = 'Namuna mijoz'
SAMPLE_CUSTOMER_PHONE = '+998900000001'
SECOND_CUSTOMER = 'Sinov mijozi'
SAMPLE_EMPLOYEE_LOGIN = 'namuna.xodim'

_FIXTURE = REPOSITORY / 'backend/src/test/java/uz/obo/platform/testing/IdentityFixture.java'


def pictures():
    """The directory pictures are written to, made if it is not there."""
    OUT.mkdir(parents=True, exist_ok=True)
    return str(OUT)


def errors_logged():
    """How many lines the backend logged at ERROR, or None when no log file was named."""
    log = os.environ.get('OBO_CHECK_LOG')
    if not log:
        return None
    return len(re.findall(r'^\S+ +ERROR \d+ ---', pathlib.Path(log).read_text(errors='replace'), re.M))


def fixture(name):
    """A text constant of the backend's test fixture. The local administrator is given the
    fixture's password, so that no password of its own is written down anywhere."""
    source = _FIXTURE.read_text(encoding='utf-8')
    found = re.search(r'String %s =\s*((?:"[^"]*"\s*\+?\s*)+);' % re.escape(name), source)
    if not found:
        raise SystemExit('IdentityFixture has no text constant %s' % name)
    return ''.join(re.findall(r'"([^"]*)"', found.group(1)))


ADMIN_PASSWORD = fixture('PASSWORD')


def sql(query):
    """Runs a statement with psql and gives what it printed, unaligned, without headers."""
    address, name = DATABASE.split('/')
    host, port = address.split(':')
    done = subprocess.run(
        ['psql', '-h', host, '-p', port, '-U', DATABASE_USER, '-d', name, '-qAtc', query],
        env={**os.environ, 'PGPASSWORD': DATABASE_PASSWORD},
        check=True, capture_output=True, text=True)
    return done.stdout.strip()


def forget_sign_in_attempts():
    """Clears the sign-in rate limiter, so that a run is not refused because of the run before."""
    sql('delete from auth_rate_limit_buckets')


def remove_accounts(user_ids):
    """Removes accounts a check made. One that has signed in is named in the audit log, which is
    append-only, and stays. Gives how many stayed."""
    kept = 0
    for user in user_ids:
        if sql("select count(*) from audit_log where actor_id='%s'" % user) != '0':
            kept += 1
            continue
        sql("begin; delete from auth_sessions where user_id='%s'; delete from customers where "
            "user_id='%s'; delete from users where id='%s'; commit;" % (user, user, user))
    return kept


class Api:
    """One client of the API: keeps its cookies and its CSRF token, as a browser would."""

    def __init__(self):
        self.cookies = {}
        self.csrf = None

    def call(self, method, path, body=None):
        """Gives the status and the answer's JSON (None when there is no body)."""
        address = urllib.parse.urlsplit(API)
        connection = http.client.HTTPConnection(address.hostname, address.port or 80, timeout=30)
        headers = {'Origin': APP}
        if self.cookies:
            headers['Cookie'] = '; '.join('%s=%s' % pair for pair in self.cookies.items())
        if self.csrf:
            headers['X-CSRF-Token'] = self.csrf
        data = None
        if body is not None:
            headers['Content-Type'] = 'application/json'
            data = json.dumps(body).encode()
        connection.request(method, path, body=data, headers=headers)
        response = connection.getresponse()
        payload = response.read()
        for key, value in response.getheaders():
            if key.lower() == 'set-cookie':
                name, content = value.split(';')[0].split('=', 1)
                self.cookies[name] = content
        return response.status, (json.loads(payload) if payload else None)

    def login(self, role, identifier, password):
        status, answer = self.call(
            'POST', '/api/auth/login', {'role': role, 'identifier': identifier, 'password': password})
        if status == 200:
            self.csrf = answer['csrfToken']
        return status, answer


def administrator():
    """An API client signed in as the local administrator."""
    forget_sign_in_attempts()
    client = Api()
    status, answer = client.login('ADMIN', ADMIN_LOGIN, ADMIN_PASSWORD)
    if status != 200:
        raise SystemExit('The administrator could not sign in (%s %s). Run seed.py first.' % (status, answer))
    return client


def place_order(product, delivery='STORE', name='Buyurtma sinovi', quantity=1, more=(), buyer=None):
    """Places an order the way a browser does and gives it as the API answered: a context, a quote
    for boxes of a product, then the order itself. `more` adds lines, each a product, a unit and a
    quantity. `buyer` is a signed-in customer's client; without one the order is a guest's. An
    order stays in the database for good: its lines and events can never be removed."""
    import datetime
    import uuid
    guest = buyer or Api()
    status, context = guest.call('GET', '/api/orders/context')
    assert status == 200, (status, context)
    if not buyer:
        guest.csrf = context['csrfToken']
    fulfillment = {'deliveryMethod': delivery, 'contactName': name, 'contactPhone': '901234567',
                   'carNumber': None, 'deliveryAddress': None, 'deliveryDetails': None, 'note': None}
    if delivery == 'DRIVER':
        wanted = datetime.datetime.now(datetime.timezone.utc) + datetime.timedelta(days=3)
        fulfillment['deliveryAddress'] = 'Chorsu, 12'
        fulfillment['requestedAt'] = wanted.strftime('%Y-%m-%dT09:30:00Z')
    status, quote = guest.call('POST', '/api/orders/quote', {
        'items': [{'productId': product, 'unit': 'BOX', 'quantity': quantity}]
        + [{'productId': other, 'unit': unit, 'quantity': many} for other, unit, many in more],
        'fulfillment': fulfillment})
    assert status == 200, (status, quote)
    status, placed = guest.call(
        'POST', '/api/orders', {'quoteToken': quote['quoteToken'], 'requestKey': str(uuid.uuid4())})
    assert status == 201 and placed['outcome'] == 'ORDER', (status, placed)
    return placed['order']


def customer(name, phone):
    """Makes a customer through the administrator, gives them a password of their own and signs
    them in. Gives the API client and the account as the API answered. The password is made up
    here and written down nowhere. `phone` is the nine digits after +998."""
    import secrets
    status, made = administrator().call(
        'POST', '/api/admin/accounts', {'role': 'CUSTOMER', 'displayName': name, 'phone': phone})
    assert status == 201, (status, made)
    client = Api()
    status, session = client.login('CUSTOMER', '+998' + phone, made['temporaryPassword'])
    assert status == 200, (status, session)
    status, session = client.call(
        'POST', '/api/auth/change-password',
        {'currentPassword': made['temporaryPassword'], 'newPassword': secrets.token_urlsafe(24) + '-7aA'})
    assert status == 200, (status, session)
    client.csrf = session['csrfToken']
    return client, made['account']


def complete_order(admin, order):
    """Takes a new order of the administrator's desk through every step to COMPLETED, gathering
    all of every line from the store on the way; only an order a driver takes is delivered. Gives the order as the API last answered."""
    path = '/api/admin/orders/%s' % order
    status, answer = admin.call('GET', path)
    assert status == 200, (status, answer)
    item = answer['item']
    for step in ('CONFIRMED', 'PREPARING', None, 'READY', 'DELIVERING', 'COMPLETED'):
        if step == 'DELIVERING' and item['deliveryMethod'] != 'DRIVER':
            continue
        if step:
            body = {'expectedVersion': item['version'], 'status': step}
            status, answer = admin.call('POST', path + '/transitions', body)
        else:
            lines = [{'position': line['position'], 'quantity': line['quantity'],
                      'fulfilledQuantity': line['quantity'], 'fulfillmentSource': 'STORE'}
                     for line in item['items']]
            body = {'expectedVersion': item['version'], 'reason': 'Yig‘ildi', 'items': lines}
            status, answer = admin.call('POST', path + '/corrections', body)
        assert status == 200, (step, status, answer)
        item = answer['item']
    return item


def employee(tag, permissions):
    """Makes an employee whose one role carries these permissions, gives them a password of
    their own and signs them in. Gives the API client, the login and the password, which is made
    up here and written down nowhere. The employee and the role stay: both are in the audit log.
    """
    import secrets
    review = {'reason': 'Tekshiruvlar uchun', 'confirmed': True}
    admin = administrator()
    login = 'sinov.%s' % tag
    status, made = admin.call(
        'POST', '/api/admin/employees', {'displayName': 'Sinov %s' % tag, 'login': login, **review})
    assert status == 201, (status, made)
    if permissions:
        status, role = admin.call(
            'POST', '/api/admin/roles', {'name': 'Sinov %s' % tag, 'permissions': permissions, **review})
        assert status == 201, (status, role)
        status, assigned = admin.call(
            'PUT', '/api/admin/employees/%s/roles' % made['item']['id'],
            {'roleIds': [role['item']['id']], 'expectedVersion': made['item']['version'], **review})
        assert status == 200, (status, assigned)
    password = secrets.token_urlsafe(24) + '-7aA'
    client = Api()
    status, session = client.login('EMPLOYEE', login, made['temporaryPassword'])
    assert status == 200, (status, session)
    status, session = client.call(
        'POST', '/api/auth/change-password',
        {'currentPassword': made['temporaryPassword'], 'newPassword': password})
    assert status == 200, (status, session)
    client.csrf = session['csrfToken']
    return client, login, password


def why(result):
    """The error code of an answer, or 'ok'."""
    return result[1]['error']['code'] if result[0] >= 400 else 'ok'


def launch(playwright):
    return playwright.chromium.launch(args=['--no-sandbox'])


def sign_in(page):
    """Signs the administrator in through the staff sign-in page."""
    page.goto(APP + '/admin/login')
    page.get_by_role('radio', name='Administrator', exact=True).check()
    page.fill('#auth-login', ADMIN_LOGIN)
    page.fill('#auth-password', ADMIN_PASSWORD)
    page.locator('main form button[type=submit]').click()
    page.wait_for_url(APP + '/admin')


def signed_in_state(browser):
    """Signs the administrator in once and gives the path of the saved browser state, for
    contexts that should start signed in."""
    forget_sign_in_attempts()
    context = browser.new_context()
    context.add_init_script("try{localStorage.setItem('obo:language:v1','uz')}catch(e){}")
    sign_in(context.new_page())
    path = os.path.join(tempfile.mkdtemp(prefix='obo-check-'), 'administrator.json')
    context.storage_state(path=path)
    context.close()
    return path


def in_uzbek(context, theme=None, lang='uz'):
    """Makes a context start in a language (and a theme), whatever the browser prefers."""
    script = "try{localStorage.setItem('obo:language:v1','%s')" % lang
    if theme:
        script += ";localStorage.setItem('obo:theme:v1','%s')" % theme
    context.add_init_script(script + '}catch(e){}')


class Tally:
    """Counts checks as they are made and says each one as it goes."""

    def __init__(self):
        self.passed = []
        self.failed = []

    def check(self, name, condition, seen=''):
        (self.passed if condition else self.failed).append(name)
        print(('ok   ' if condition else 'FAIL ') + name, '' if condition else seen, flush=True)

    def finish(self):
        print('%d passed, %d failed' % (len(self.passed), len(self.failed)))
        sys.exit(1 if self.failed else 0)
