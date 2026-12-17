import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import { Badge, DisclosureRow } from './DisclosureRow'

function row(open: boolean, onToggle = () => undefined, muted?: boolean) {
  return (
    <ul>
      <DisclosureRow
        id="thing-1"
        name="Dilnoza"
        about={
          <>
            <span>dilnoza.kassa</span> <Badge>Xodim</Badge> <Badge kind="danger">O‘chirilgan</Badge>
          </>
        }
        muted={muted}
        open={open}
        onToggle={onToggle}
      >
        <button type="button">Parolni tiklash</button>
      </DisclosureRow>
    </ul>
  )
}

describe('DisclosureRow', () => {
  it('folded, is one button named by the thing and described by the rest it says', () => {
    const onToggle = vi.fn()
    render(row(false, onToggle))

    const summary = screen.getByRole('button')
    expect(summary).toHaveAccessibleName('Dilnoza')
    expect(summary).toHaveAccessibleDescription('dilnoza.kassa Xodim O‘chirilgan')
    expect(summary).toHaveAttribute('aria-expanded', 'false')
    // Nothing is promised that is not on the page.
    expect(summary).not.toHaveAttribute('aria-controls')
    expect(screen.getByRole('listitem', { name: 'Dilnoza' })).toHaveAttribute('data-muted', 'false')
    expect(screen.getByText('O‘chirilgan')).toHaveAttribute('data-kind', 'danger')
    expect(screen.getByText('Xodim')).not.toHaveAttribute('data-kind')

    fireEvent.click(summary)
    expect(onToggle).toHaveBeenCalledTimes(1)
  })

  it('open, shows what it holds and says where that is', () => {
    render(row(true, undefined, true))

    const summary = screen.getByRole('button', { name: 'Dilnoza' })
    expect(summary).toHaveAttribute('aria-expanded', 'true')
    const panel = document.getElementById(summary.getAttribute('aria-controls') ?? '')
    expect(panel).toContainElement(screen.getByRole('button', { name: 'Parolni tiklash' }))
    // The row's own button does not hold its actions: a button inside a button is no button.
    expect(summary).not.toContainElement(panel)
    expect(screen.getByRole('listitem', { name: 'Dilnoza' })).toHaveAttribute('data-muted', 'true')
  })
})
