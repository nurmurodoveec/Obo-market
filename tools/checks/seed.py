"""Puts into a local database the accounts the checks work with. Safe to run again.

The backend's `local` profile already loads a sample catalog. This adds the administrator (the
only one the database allows), two customers at retail prices, an employee and three roles. The administrator
gets the backend test fixture's password; the others get the temporary password the API hands
out and never sign in.

Never run this against a database that matters: it writes accounts into it.
"""

import lib

REVIEW = {'reason': 'Tekshiruvlar uchun', 'confirmed': True}

if lib.sql("select count(*) from users where role = 'ADMIN'") == '0':
    lib.sql("insert into users (id, role, login, password_hash, enabled, must_change_password) "
            "values (gen_random_uuid(), 'ADMIN', '%s', '%s', true, false)"
            % (lib.ADMIN_LOGIN, lib.fixture('PASSWORD_HASH')))
    print('administrator made:', lib.ADMIN_LOGIN)
elif lib.sql("select count(*) from users where role = 'ADMIN' and login = '%s'" % lib.ADMIN_LOGIN) == '0':
    raise SystemExit('This database has another administrator: it is not a database for these checks.')

admin = lib.administrator()


def customer(name, phone):
    """A customer at retail prices. One the administrator creates starts with wholesale prices;
    the checks expect to grant those themselves."""
    if lib.sql("select count(*) from customers where display_name = '%s'" % name) != '0':
        return
    status, answer = admin.call(
        'POST', '/api/admin/accounts', {'role': 'CUSTOMER', 'displayName': name, 'phone': phone})
    assert status == 201, (status, answer)
    status, answer = admin.call(
        'PATCH', '/api/admin/accounts/%s/wholesale' % answer['account']['id'],
        {'approved': False, 'expectedApproved': True})
    assert status == 200, (status, answer)
    print('customer made:', name)


customer(lib.SAMPLE_CUSTOMER, lib.SAMPLE_CUSTOMER_PHONE[4:])
customer(lib.SECOND_CUSTOMER, '900000002')

for name, permissions in (('Terimchi', ['orders.pick', 'customers.lookup']),
                          ('Kassir', ['customers.lookup']),
                          ('Kuzatuvchi', [])):
    if lib.sql("select count(*) from employee_roles where name = '%s'" % name) == '0':
        status, answer = admin.call(
            'POST', '/api/admin/roles', {'name': name, 'permissions': permissions, **REVIEW})
        assert status == 201, (status, answer)
        print('role made:', name)

if lib.sql("select count(*) from users where login = '%s'" % lib.SAMPLE_EMPLOYEE_LOGIN) == '0':
    status, answer = admin.call(
        'POST', '/api/admin/employees',
        {'displayName': 'Namuna xodim', 'login': lib.SAMPLE_EMPLOYEE_LOGIN, **REVIEW})
    assert status == 201, (status, answer)
    print('employee made:', lib.SAMPLE_EMPLOYEE_LOGIN)

print('ready: %s products, %s customers, %s employees, %s roles' % (
    lib.sql('select count(*) from products'), lib.sql('select count(*) from customers'),
    lib.sql('select count(*) from employees'), lib.sql('select count(*) from employee_roles')))
