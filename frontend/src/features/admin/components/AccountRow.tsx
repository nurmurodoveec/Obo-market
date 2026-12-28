import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import type { Account } from '../model'
import type { AccountChange } from '../queries'
import { Badge, DisclosureRow } from '../ui/DisclosureRow'
import shared from '../Workspace.module.css'

interface AccountRowProps {
  account: Account
  /** Whether this is the row whose actions are shown. */
  open: boolean
  /** The change waiting for a yes or no, if one was started on this account. */
  asking: AccountChange | null
  /** Whether a confirmed change to this account is on its way. */
  pending: boolean
  /** Why the last change to this account failed, if it did. */
  error: MessageKey | null
  /** Where the list is (its filter, as the address has it), for the pages a row leads to. */
  from: string
  onToggle: () => void
  onAsk: (change: AccountChange) => void
  onConfirm: () => void
  onCancel: () => void
}

/** What can be done to an account, in the order the actions appear. */
function changesFor(account: Account): AccountChange[] {
  const wholesale: AccountChange[] =
    account.role === 'CUSTOMER' ? [account.wholesaleApproved ? 'withdraw' : 'grant'] : []
  return [...wholesale, account.enabled ? 'disable' : 'enable', 'reset']
}

/** The changes that take something away; the rest give or restore. */
const TAKES_AWAY: readonly AccountChange[] = ['withdraw', 'disable']

/**
 * One account in the administrator's list. Closed, it says who it is and what matters about it;
 * open, it offers its changes, and each change asks before it is made.
 */
export function AccountRow(props: AccountRowProps) {
  const { t } = useI18n()
  const { account, asking, pending, error } = props
  const id = `account-${account.id}`

  return (
    <DisclosureRow
      id={id}
      name={account.displayName}
      muted={!account.enabled}
      open={props.open}
      onToggle={props.onToggle}
      about={
        <>
          {/* The spaces keep the parts apart when they are read out as one description. */}
          <span>{account.phone ?? account.login}</span>{' '}
          <Badge>{t(`admin.role.${account.role}`)}</Badge>{' '}
          {account.role === 'CUSTOMER' && (
            <>
              <Badge kind={account.wholesaleApproved ? 'accent' : undefined}>
                {t(
                  account.wholesaleApproved
                    ? 'admin.accounts.badge.wholesale'
                    : 'admin.accounts.badge.retail',
                )}
              </Badge>{' '}
            </>
          )}
          {!account.enabled && (
            <>
              <Badge kind="danger">{t('admin.accounts.badge.disabled')}</Badge>{' '}
            </>
          )}
          {account.mustChangePassword && <Badge>{t('admin.accounts.badge.temporary')}</Badge>}
        </>
      }
    >
      {asking ? (
        <div className={shared.confirm} role="group" aria-labelledby={`${id}-question`}>
          <p id={`${id}-question`}>{t(`admin.accounts.confirm.${asking}`)}</p>
          <div className={shared.actions}>
            <button
              type="button"
              className={shared.primary}
              disabled={pending}
              autoFocus
              onClick={props.onConfirm}
            >
              {pending ? t('auth.submitting') : t('admin.confirm')}
            </button>
            <button
              type="button"
              className={shared.secondary}
              disabled={pending}
              onClick={props.onCancel}
            >
              {t('admin.cancel')}
            </button>
          </div>
        </div>
      ) : (
        <div className={shared.rows}>
          {/* A customer's profile, and the prices agreed with it; an account without one has none. */}
          {account.role === 'CUSTOMER' && account.customerId && (
            <>
              <Link
                className={shared.rowAction}
                to={`/admin/accounts/${account.customerId}/profile`}
                state={{ from: props.from }}
              >
                {t('admin.customer.open')}
              </Link>
              <Link
                className={shared.rowAction}
                to={`/admin/accounts/${account.customerId}/prices`}
                state={{
                  from: props.from,
                  name: account.displayName,
                  wholesale: account.wholesaleApproved,
                }}
              >
                {t('admin.prices.open')}
              </Link>
            </>
          )}
          {changesFor(account).map((change) => (
            <button
              key={change}
              type="button"
              className={shared.rowAction}
              data-danger={TAKES_AWAY.includes(change)}
              onClick={() => props.onAsk(change)}
            >
              {t(`admin.accounts.action.${change}`)}
            </button>
          ))}
        </div>
      )}
      {error && (
        <p className={shared.error} role="alert">
          {t(error)}
        </p>
      )}
    </DisclosureRow>
  )
}
