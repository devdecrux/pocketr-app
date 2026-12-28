import { describe, expect, it, vi } from 'vitest'
import { api } from '@/api/http'

// The real endpoint module over the globally mocked HTTP client.
vi.unmock('@/api/banking')
const { listInbox } = await import('@/api/banking')

describe('inbox requests', () => {
  it('asks for one page at a time, with string query values', async () => {
    const json = vi.fn().mockResolvedValue({})
    vi.mocked(api.get).mockReturnValue({ json } as never)

    await listInbox(0, 15)
    await listInbox(2, 50)

    expect(vi.mocked(api.get).mock.calls).toEqual([
      ['/api/v1/banking/inbox', { searchParams: { page: '0', size: '15' } }],
      ['/api/v1/banking/inbox', { searchParams: { page: '2', size: '50' } }],
    ])
  })
})
