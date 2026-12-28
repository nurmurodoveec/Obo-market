import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { I18nProvider } from '@/shared/i18n/I18nProvider'
import { ReviewFields } from './ReviewFields'

function fields() {
  render(
    <I18nProvider>
      <form aria-label="change">
        <ReviewFields id="change" />
      </form>
    </I18nProvider>,
  )
  const form = screen.getByRole<HTMLFormElement>('form')
  const reason = screen.getByRole<HTMLTextAreaElement>('textbox')
  fireEvent.click(screen.getByRole('checkbox'))
  return { form, reason, write: (value: string) => fireEvent.change(reason, { target: { value } }) }
}

describe('the reason and confirmation of a change', () => {
  it('does not let the form be sent with no reason', () => {
    const { form, reason } = fields()

    expect(form.checkValidity()).toBe(false)
    expect(reason.validity.valueMissing).toBe(true)
  })

  it('does not let the form be sent with a reason of nothing but spaces, and says why', () => {
    const { form, reason, write } = fields()

    for (const blank of [' ', '   ', '\n\t ', '\u00a0']) {
      write(blank)

      expect(form.checkValidity(), JSON.stringify(blank)).toBe(false)
      expect(reason.validationMessage).not.toBe('')
      expect(reason.validity.customError).toBe(true)
    }
  })

  it('lets it be sent once there is a reason, spaces around it or not', () => {
    const { form, reason, write } = fields()

    write('   ')
    write('  Yangi smena ')

    expect(reason.validity.customError).toBe(false)
    expect(form.checkValidity()).toBe(true)
  })

  it('goes back to asking for a reason when the field is emptied', () => {
    const { form, reason, write } = fields()

    write('   ')
    write('')

    expect(reason.validity.customError).toBe(false)
    expect(reason.validity.valueMissing).toBe(true)
    expect(form.checkValidity()).toBe(false)
  })
})
