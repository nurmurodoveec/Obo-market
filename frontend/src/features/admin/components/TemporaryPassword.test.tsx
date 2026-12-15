import { fireEvent, render, screen } from '@testing-library/react'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { TemporaryPassword } from './TemporaryPassword'

const PASSWORD = 'p'.repeat(43)
function show(onClose = vi.fn()) {
  render(
    <I18nProvider initialLang="uz">
      <TemporaryPassword name="Dilnoza" password={PASSWORD} onClose={onClose} />
    </I18nProvider>,
  )
  return onClose
}

afterEach(() => vi.unstubAllGlobals())

describe('TemporaryPassword', () => {
  it('copies the password and says so', async () => {
    const writeText = vi.fn<(text: string) => Promise<void>>().mockResolvedValue()
    vi.stubGlobal('navigator', { clipboard: { writeText } })
    show()

    fireEvent.click(screen.getByRole('button', { name: 'Nusxa olish' }))

    expect(await screen.findByText('Nusxa olindi')).toBeInTheDocument()
    expect(writeText).toHaveBeenCalledWith(PASSWORD)
  })

  it('stays usable where the clipboard is not available', async () => {
    vi.stubGlobal('navigator', {
      clipboard: { writeText: () => Promise.reject(new Error('denied')) },
    })
    show()

    fireEvent.click(screen.getByRole('button', { name: 'Nusxa olish' }))
    await Promise.resolve()

    expect(screen.queryByText('Nusxa olindi')).toBeNull()
    expect(screen.getByRole('textbox')).toHaveValue(PASSWORD)
    expect(screen.getByRole('textbox')).toHaveAttribute('readonly')
  })

  it('says whose it is, that it is shown once, and closes when asked', () => {
    const onClose = show()

    expect(screen.getByText('Dilnoza uchun')).toBeInTheDocument()
    expect(screen.getByText(/Faqat hozir ko‘rsatiladi/)).toBeInTheDocument()
    fireEvent.click(screen.getByRole('button', { name: 'Yopish' }))
    expect(onClose).toHaveBeenCalledOnce()
  })
})
