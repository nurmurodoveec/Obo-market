import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import type { Account } from '../model'
import type { AccountChange } from '../queries'
import styles from './AccountRow.module.css'

interface AccountRowProps {
  account: Account
  /** The change waiting for a yes or no, if one was started on this account. */
  asking: AccountChange | null
  /** Whether a confirmed change to this account is on its way. */
  pending: boolean
  /** Why the last change to this account failed, if it did. */
  error: MessageKey | null
  onAsk: (change: AccountChange) => void
  onConfirm: () => void
  onCancel: () => void
}

/** What can be done to an account, in the order the buttons appear. */
function changesFor(account: Account): AccountChange[] {
  const wholesale: AccountChange[] =
    account.role === 'CUSTOMER' ? [account.wholesaleApproved ? 'withdraw' : 'grant'] : []
  return [...wholesale, account.enabled ? 'disable' : 'enable', 'reset']
}

/** One account in the administrator's list, with its changes and their confirmation. */
export function AccountRow(props: AccountRowProps) {
  const { t } = useI18n()
  const { account, asking, pending, error } = props
  const titleId = `account-${account.id}`

  return (
    <li className={styles.row} aria-labelledby={titleId} data-disabled={!account.enabled}>
      <div className={styles.who}>
        <b id={titleId}>{account.displayName}</b>
        <span>{account.phone ?? account.login}</span>
      </div>
      <ul className={styles.badges}>
        <li>{t(`admin.role.${account.role}`)}</li>
        {account.role === 'CUSTOMER' && (
          <li data-kind={account.wholesaleApproved ? 'wholesale' : undefined}>
            {t(
              account.wholesaleApproved
                ? 'admin.accounts.badge.wholesale'
                : 'admin.accounts.badge.retail',
            )}
          </li>
        )}
        {!account.enabled && <li data-kind="disabled">{t('admin.accounts.badge.disabled')}</li>}
        {account.mustChangePassword && <li>{t('admin.accounts.badge.temporary')}</li>}
      </ul>

      {asking ? (
        <div className={styles.confirm} role="group" aria-labelledby={`${titleId}-question`}>
          <p id={`${titleId}-question`}>{t(`admin.accounts.confirm.${asking}`)}</p>
          <button
            type="button"
            className={styles.yes}
            disabled={pending}
            autoFocus
            onClick={props.onConfirm}
          >
            {pending ? t('auth.submitting') : t('admin.confirm')}
          </button>
          <button
            type="button"
            className={styles.action}
            disabled={pending}
            onClick={props.onCancel}
          >
            {t('admin.cancel')}
          </button>
        </div>
      ) : (
        <div className={styles.actions}>
          {changesFor(account).map((change) => (
            <button
              key={change}
              type="button"
              className={styles.action}
              onClick={() => props.onAsk(change)}
            >
              {t(`admin.accounts.action.${change}`)}
            </button>
          ))}
        </div>
      )}
      {error && (
        <p className={styles.error} role="alert">
          {t(error)}
        </p>
      )}
    </li>
  )
}
