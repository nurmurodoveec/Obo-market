import { useState } from 'react'
import styles from './ProductImage.module.css'

/** Product photo, or a neutral placeholder when there is none or it fails to load. */
export function ProductImage({
  src,
  alt,
  fit = 'contain',
}: {
  src: string | null
  alt: string
  fit?: 'contain' | 'cover'
}) {
  const [failedSrc, setFailedSrc] = useState<string | null>(null)
  if (!src || failedSrc === src)
    return <span className={styles.placeholder} role="img" aria-label={alt} />
  return (
    <img
      className={fit === 'cover' ? styles.cover : styles.contain}
      src={src}
      alt={alt}
      loading="lazy"
      decoding="async"
      onError={() => setFailedSrc(src)}
    />
  )
}
