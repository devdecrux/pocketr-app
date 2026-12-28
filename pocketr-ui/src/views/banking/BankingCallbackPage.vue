<script setup lang="ts">
/**
 * Where the bank sends the user back to: reads `code` and `state` (or `error`, when the user
 * cancelled at the bank), completes the connection once and offers to choose its accounts. The
 * connection is complete either way: closing the dialog leaves the choice for Settings.
 */
import { onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { useRoute, useRouter } from 'vue-router'
import { completeCallback } from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppPageHeading from '@/components/page/AppPageHeading.vue'
import AppContent from '@/layout/AppContent.vue'
import { PAGE_STACK_CLASS } from '@/styles/page'
import type { BankAccountChoices } from '@/types/banking'
import BankAccountPairingDialog from '@/views/banking/BankAccountPairingDialog.vue'

const { t } = useI18n()
const route = useRoute()
const router = useRouter()

const choices = ref<BankAccountChoices | null>(null)
const error = ref('')

function queryValue(name: string): string {
  const value = route.query[name]
  return (Array.isArray(value) ? value[0] : value) ?? ''
}

function goToSettings(): void {
  void router.replace({ name: 'settings' })
}

onMounted(async () => {
  const code = queryValue('code')
  const state = queryValue('state')
  const isDenied = Boolean(queryValue('error'))
  // The state is single-use: drop it from the URL so a reload or back navigation cannot post it again.
  await router.replace({ name: 'banking-callback', query: {} })
  if (isDenied) {
    error.value = t('views.banking.callback.cancelled')
    return
  }
  if (!code || !state) {
    error.value = t('views.banking.callback.invalid')
    return
  }

  try {
    choices.value = await completeCallback({ code, state })
  } catch (caught: unknown) {
    error.value = resolveErrorMessage(caught, t('errors.banking.callback'))
  }
})
</script>

<template>
  <AppContent :title="t('views.banking.callback.title')">
    <div :class="PAGE_STACK_CLASS">
      <AppPageHeading :title="t('views.banking.callback.title')" />

      <template v-if="error">
        <FormMessage tone="error" :message="error" />
        <div>
          <UButton
            size="xl"
            to="/settings"
            color="neutral"
            variant="outline"
            :label="t('views.banking.callback.backToSettings')"
          />
        </div>
      </template>
      <p v-else-if="!choices" class="text-sm text-muted">
        {{ t('views.banking.callback.working') }}
      </p>
    </div>

    <BankAccountPairingDialog
      v-if="choices"
      :open="true"
      :choices="choices"
      @update:open="goToSettings"
    />
  </AppContent>
</template>
