import type { SaveBankProviderRequest } from '@/types/banking'

/** The backend refuses a larger key; checked here so the file is refused when picked. */
export const MAX_PRIVATE_KEY_BYTES = 16 * 1024

/**
 * Where Enable Banking sends the user back to: the callback page of this app. Empty when the app is
 * not open over HTTPS, which the redirect URL requires.
 */
export function defaultRedirectUrl(origin: string): string {
  return origin.startsWith('https://') ? `${origin}/banking/callback` : ''
}

/**
 * The save request. `privateKeyPem` is added only when a new key was picked: leaving it out keeps
 * the stored key, which the server never returns.
 */
export function buildSaveRequest(
  form: { applicationId: string; redirectUrl: string },
  pickedKeyPem: string | null,
): SaveBankProviderRequest {
  const settings: Record<string, string> = {
    applicationId: form.applicationId.trim(),
    redirectUrl: form.redirectUrl.trim(),
  }
  if (pickedKeyPem !== null) settings.privateKeyPem = pickedKeyPem
  return { settings }
}
