import { Link } from 'react-router-dom'
import { useI18n } from '@/shared/i18n/I18nProvider'
import { CartIcon } from '@/shared/ui/icons'
import { useCartLines } from '../store'
import styles from './CartLink.module.css'

/** The header's way into the cart, with the number of different lines in it. */
export function CartLink() {
  const { t } = useI18n()
  const lines = useCartLines().length
  return (
    <Link
      to="/cart"
      className={styles.link}
      aria-label={lines > 0 ? `${t('cart.title')}: ${lines}` : t('cart.title')}
    >
      <CartIcon />
      {lines > 0 && <span className={styles.count}>{lines}</span>}
    </Link>
  )
}
