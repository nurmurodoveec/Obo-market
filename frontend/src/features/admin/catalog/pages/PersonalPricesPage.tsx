import { useState } from 'react'
import { Navigate, useLocation, useParams } from 'react-router-dom'
import { ApiError } from '@/shared/api/http'
import { useI18n } from '@/shared/i18n/I18nProvider'
import type { MessageKey } from '@/shared/i18n/messages'
import { EmptyState, ErrorState, Skeleton } from '@/shared/ui/states'
import { isCatalogOutOfDate, priceErrorMessage } from '../../errors'
import { BackLink } from '../../ui/BackLink'
import shared from '../../Workspace.module.css'
import { useWorkspace } from '../../workspace'
import { useCustomerProfile } from '../../customers/queries'
import catalog from '../Catalog.module.css'
import { readFrom } from '../outcome'
import { NewPriceForm } from '../personal-prices/NewPriceForm'
import styles from '../personal-prices/PersonalPrices.module.css'
import { PriceRow } from '../personal-prices/PriceRow'
import {
  useAgreePersonalPrice,
  usePersonalPrices,
  useWithdrawPersonalPrice,
} from '../personal-prices/queries'

const ID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
/**
 * How many prices are shown at first, and how many more each time more are asked for. Each row
 * reads its own product, so this is also how many products are asked for at once.
 */
const PRICES_AT_A_TIME = 20

/**
 * What the page that led here said about the customer. The list of accounts knows the name and
 * whether the customer has wholesale prices; the profile page knows neither is needed here.
 */
function readCustomer(state: unknown): { name: string | null; wholesale: boolean | null } {
  const said = typeof state === 'object' && state !== null ? (state as Record<string, unknown>) : {}
  return {
    name: typeof said.name === 'string' ? said.name : null,
    wholesale: typeof said.wholesale === 'boolean' ? said.wholesale : null,
  }
}

/**
 * The prices agreed with one customer: what they pay for a package of a product instead of the
 * listed price. The address names the customer's profile. Who that is is read from the profile;
 * until it is, the name the list of accounts handed over stands in. Whether the customer has
 * wholesale prices is known only from that list (the profile does not say), so a page opened by
 * its address alone cannot warn that the prices do not count yet.
 */
export function PersonalPricesPage() {
  const { t } = useI18n()
  const { session } = useWorkspace()
  const { customerId = '' } = useParams()
  const { state } = useLocation()
  const allowed = session.user.role === 'ADMIN' && ID.test(customerId)
  const prices = usePersonalPrices(customerId, allowed)
  const profile = useCustomerProfile(customerId, allowed)
  const agree = useAgreePersonalPrice(customerId, session)
  const withdraw = useWithdrawPersonalPrice(customerId, session)
  const [adding, setAdding] = useState(false)
  /** One price is open at a time; `doing` is what was chosen for it, once something is. */
  const [open, setOpen] = useState<{ id: string; doing: 'change' | 'withdraw' | null } | null>(null)
  /** What was just done, to say so. */
  const [done, setDone] = useState<{ said: MessageKey; name: string } | null>(null)
  /** Why a change was dropped: the price it was made to is not what the page showed. */
  const [notice, setNotice] = useState<MessageKey | null>(null)
  const [shown, setShown] = useState(PRICES_AT_A_TIME)

  if (!allowed) return <Navigate to="/admin" replace />

  const said = readCustomer(state)
  const name = profile.data?.displayName ?? said.name
  const begin = () => {
    agree.reset()
    withdraw.reset()
    setDone(null)
    setNotice(null)
  }
  /** A refusal that means the page is behind ends what was begun; any other is said in place. */
  const dropIfOutOfDate = (error: unknown) => {
    if (!isCatalogOutOfDate(error)) return
    setNotice(priceErrorMessage(error))
    setAdding(false)
    setOpen(null)
  }
  const list = prices.data

  return (
    <div className={shared.page}>
      <BackLink to={`/admin/accounts${readFrom(state)}`} label={t('admin.nav.accounts')} />
      <div className={shared.head}>
        <div className={styles.title}>
          <h1>{t('admin.prices.title')}</h1>
          {name && <p className={styles.customer}>{name}</p>}
        </div>
        {list && !adding && (
          <button
            type="button"
            className={shared.primary}
            onClick={() => {
              begin()
              setOpen(null)
              setAdding(true)
            }}
          >
            {t('admin.prices.add')}
          </button>
        )}
      </div>
      <p className={shared.lead}>{t('admin.prices.lead')}</p>
      {said.wholesale === false && (
        <p className={shared.warning}>{t('admin.prices.notWholesale')}</p>
      )}

      {done && (
        <p className={catalog.status} role="status">
          {t(done.said, { name: done.name })}
        </p>
      )}
      {notice && (
        <p className={shared.error} role="alert">
          {t(notice)}
        </p>
      )}
      {prices.isError &&
        !list &&
        (prices.error instanceof ApiError && prices.error.status === 404 ? (
          <p className={shared.error} role="alert">
            {t('admin.customer.none')}
          </p>
        ) : (
          <ErrorState onRetry={() => void prices.refetch()} />
        ))}
      {prices.isPending && <Skeleton className={shared.loading} />}

      {list && adding && (
        <NewPriceForm
          prices={list}
          pending={agree.isPending}
          error={agree.isError ? priceErrorMessage(agree.error) : null}
          onCancel={() => {
            agree.reset()
            setAdding(false)
          }}
          onSubmit={(agreement, name) =>
            agree.mutate(agreement, {
              onSuccess: () => {
                setDone({ said: 'admin.prices.saved', name })
                setAdding(false)
              },
              onError: dropIfOutOfDate,
            })
          }
        />
      )}

      {list && (
        <>
          <p className={shared.count} aria-live="polite">
            {t('admin.prices.count', { count: list.length })}
          </p>
          {list.length === 0 ? (
            <EmptyState title={t('admin.prices.empty')} />
          ) : (
            <ul className={shared.list}>
              {list.slice(0, shown).map((price) => {
                const mine = open?.id === price.id
                const failed = mine && open.doing === 'withdraw' ? withdraw : agree
                return (
                  <PriceRow
                    key={price.id}
                    price={price}
                    open={mine}
                    doing={mine ? open.doing : null}
                    pending={mine && (agree.isPending || withdraw.isPending)}
                    error={mine && failed.isError ? priceErrorMessage(failed.error) : null}
                    onToggle={() => {
                      begin()
                      setAdding(false)
                      setOpen(mine ? null : { id: price.id, doing: null })
                    }}
                    onStart={(doing) => {
                      begin()
                      setOpen({ id: price.id, doing })
                    }}
                    onCancel={() => {
                      begin()
                      setOpen({ id: price.id, doing: null })
                    }}
                    onChange={(amount, name) =>
                      agree.mutate(
                        {
                          productId: price.productId,
                          unit: price.unit,
                          amount,
                          version: price.version,
                        },
                        {
                          onSuccess: () => {
                            setDone({ said: 'admin.prices.saved', name })
                            setOpen({ id: price.id, doing: null })
                          },
                          onError: dropIfOutOfDate,
                        },
                      )
                    }
                    onWithdraw={(name) =>
                      withdraw.mutate(price, {
                        onSuccess: () => {
                          setDone({ said: 'admin.prices.withdrawn', name })
                          setOpen(null)
                        },
                        onError: dropIfOutOfDate,
                      })
                    }
                  />
                )
              })}
            </ul>
          )}
          {list.length > shown && (
            <button
              type="button"
              className={shared.secondary}
              onClick={() => setShown((count) => count + PRICES_AT_A_TIME)}
            >
              {t('admin.prices.more', {
                count: Math.min(PRICES_AT_A_TIME, list.length - shown),
              })}
            </button>
          )}
        </>
      )}
    </div>
  )
}
