import { fireEvent, screen } from '@testing-library/react'
import { useLocation } from 'react-router-dom'
import { describe, expect, it } from 'vitest'
import { show } from '../testing/workspace'
import { BackLink } from './BackLink'

function Arrived() {
  return <p>arrived with {JSON.stringify(useLocation().state)}</p>
}

describe('BackLink', () => {
  it('is named after where it leads, and takes the list back as it was left', async () => {
    show(
      [
        {
          path: '/admin/products/7',
          element: (
            <BackLink
              to="/admin/products?page=2"
              label="Mahsulotlar"
              state={{ outcome: 'saved' }}
            />
          ),
        },
        { path: '/admin/products', element: <Arrived /> },
      ],
      '/admin/products/7',
    )

    const back = screen.getByRole('link', { name: 'Mahsulotlar' })
    expect(back).toHaveAttribute('href', '/admin/products?page=2')
    // The arrow is drawn, not said: the name alone is what a screen reader hears.
    expect(back.querySelector('svg')).toHaveAttribute('aria-hidden', 'true')
    // A wide screen hides only the links that lead to the list of sections.
    expect(back).toHaveAttribute('data-sections', 'false')
    fireEvent.click(back)

    expect(await screen.findByText('arrived with {"outcome":"saved"}')).toBeInTheDocument()
  })

  it('says when it leads to the list of sections, which a wide screen keeps in view', () => {
    show(
      [
        {
          path: '/admin/products',
          element: <BackLink to="/admin" label="Boshqaruv" toTheSections />,
        },
      ],
      '/admin/products',
    )

    expect(screen.getByRole('link', { name: 'Boshqaruv' })).toHaveAttribute('data-sections', 'true')
  })
})
