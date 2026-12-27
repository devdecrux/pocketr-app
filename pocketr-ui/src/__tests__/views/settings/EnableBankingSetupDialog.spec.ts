import { flushPromises } from '@vue/test-utils'
import { h } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import { saveProvider } from '@/api/banking'
import { MAX_PRIVATE_KEY_BYTES } from '@/views/settings/enableBankingSetup'
import EnableBankingSetupDialog from '@/views/settings/EnableBankingSetupDialog.vue'
import { alertText, buttonIn, click, dialogByTitle, typeInto } from '@/__tests__/support/dom'
import { httpError } from '@/__tests__/support/fixtures'
import { mountInApp } from '@/__tests__/support/mount'

const REDIRECT_URL = 'https://pocketr.example/banking/callback'
const PEM = '-----BEGIN PRIVATE KEY-----'

async function openDialog(): Promise<HTMLElement> {
  mountInApp(() =>
    h(EnableBankingSetupDialog, {
      open: true,
      provider: {
        provider: 'ENABLE_BANKING',
        configured: true,
        settings: { applicationId: 'app-1', redirectUrl: REDIRECT_URL },
      },
    }),
  )
  await flushPromises()
  return dialogByTitle('Enable Banking setup')
}

/** Opens the picker through its button and chooses `file`, as the browser's file dialog would. */
async function pickKey(dialog: HTMLElement, buttonName: string, file: File): Promise<void> {
  await click(buttonIn(dialog, buttonName))
  const input = document.body.querySelector<HTMLInputElement>('input[type="file"]')!
  Object.defineProperty(input, 'files', { value: [file], configurable: true })
  input.dispatchEvent(new Event('change'))
  await vi.waitFor(async () => {
    await flushPromises()
    expect(dialog.querySelector('[data-test="bank-key-clear"]') ?? alertText(dialog)).toBeTruthy()
  })
}

describe('EnableBankingSetupDialog private key', () => {
  it('sends the picked key, also when the same file is picked again after removing it', async () => {
    const dialog = await openDialog()
    const file = new File([PEM], 'key.pem')

    await pickKey(dialog, 'Replace key file', file)
    await click(buttonIn(dialog, 'Remove selected key file'))
    await pickKey(dialog, 'Replace key file', file)
    await click(buttonIn(dialog, 'Save'))

    await vi.waitFor(() => expect(saveProvider).toHaveBeenCalled())
    expect(saveProvider).toHaveBeenCalledExactlyOnceWith('ENABLE_BANKING', {
      settings: { applicationId: 'app-1', redirectUrl: REDIRECT_URL, privateKeyPem: PEM },
    })
  })

  it('never sends a removed or an oversized key file, so the stored key is kept', async () => {
    const dialog = await openDialog()

    await pickKey(dialog, 'Replace key file', new File([PEM], 'key.pem'))
    await click(buttonIn(dialog, 'Remove selected key file'))
    await pickKey(
      dialog,
      'Replace key file',
      new File([new Uint8Array(MAX_PRIVATE_KEY_BYTES + 1)], 'big.pem'),
    )
    expect(alertText(dialog)).toContain('too large')
    await typeInto(
      dialog.querySelector<HTMLInputElement>('#enable-banking-application-id')!,
      'app-2',
    )
    await click(buttonIn(dialog, 'Save'))

    expect(saveProvider).toHaveBeenCalledExactlyOnceWith('ENABLE_BANKING', {
      settings: { applicationId: 'app-2', redirectUrl: REDIRECT_URL },
    })
  })

  it('keeps the picked key after a failed save, so a retry sends it', async () => {
    vi.mocked(saveProvider).mockRejectedValueOnce(httpError('Invalid key'))
    const dialog = await openDialog()

    await pickKey(dialog, 'Replace key file', new File([PEM], 'key.pem'))
    await click(buttonIn(dialog, 'Save'))
    await vi.waitFor(() => expect(alertText(dialog)).toContain('Invalid key'))
    await click(buttonIn(dialog, 'Save'))

    await vi.waitFor(() => expect(saveProvider).toHaveBeenCalledTimes(2))
    expect(saveProvider).toHaveBeenLastCalledWith('ENABLE_BANKING', {
      settings: { applicationId: 'app-1', redirectUrl: REDIRECT_URL, privateKeyPem: PEM },
    })
  })
})
