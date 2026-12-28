<script setup lang="ts">
/**
 * Sync now: asks for the days to fetch, by default yesterday only, and syncs all of the user's banks.
 * Stays open with a message when any of them failed or a transaction could not be imported.
 */
import { parseDate } from '@internationalized/date'
import { computed, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { syncNow } from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import AppDateField from '@/components/fields/AppDateField.vue'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppFormOverlay from '@/components/overlays/AppFormOverlay.vue'
import { todayIso } from '@/utils/dates'

const FORM_ID = 'sync-banks-form'

/** `synced`: a sync was attempted; also after a failure, because some banks may have been synced. */
const emit = defineEmits<{ synced: [] }>()

const { t } = useI18n()

const isOpen = ref(false)
const isBusy = ref(false)
const error = ref('')
const notImportedCount = ref(0)
const dateFrom = ref('')
const dateTo = ref('')
// ISO dates compare as text.
const isRangeValid = computed(() => dateFrom.value <= dateTo.value)

function open(): void {
  const yesterday = parseDate(todayIso()).subtract({ days: 1 }).toString()
  dateFrom.value = yesterday
  dateTo.value = yesterday
  error.value = ''
  notImportedCount.value = 0
  isOpen.value = true
}

function onOpenChange(next: boolean): void {
  if (!isBusy.value) isOpen.value = next
}

async function onSubmit(): Promise<void> {
  if (isBusy.value || !isRangeValid.value) return
  error.value = ''
  notImportedCount.value = 0
  isBusy.value = true
  try {
    const result = await syncNow({ dateFrom: dateFrom.value, dateTo: dateTo.value })
    notImportedCount.value = result.notImportedCount
    if (result.failedBanks.length > 0) {
      error.value = t('errors.banking.syncFailedBanks', { banks: result.failedBanks.join(', ') })
    }
    isOpen.value = Boolean(error.value) || notImportedCount.value > 0
  } catch (caught: unknown) {
    error.value = resolveErrorMessage(caught, t('errors.banking.sync'))
  } finally {
    isBusy.value = false
    emit('synced')
  }
}

defineExpose({ open })
</script>

<template>
  <AppFormOverlay
    :open="isOpen"
    :title="t('views.settings.banking.sync')"
    :description="t('views.settings.banking.syncRange.description')"
    :form-id="FORM_ID"
    :submit-label="
      isBusy ? t('views.settings.banking.syncing') : t('views.settings.banking.syncRange.submit')
    "
    :loading="isBusy"
    :submit-disabled="!isRangeValid"
    @update:open="onOpenChange"
  >
    <form :id="FORM_ID" novalidate class="flex flex-col gap-4" @submit.prevent="onSubmit">
      <FormMessage v-if="error" tone="error" :message="error" />
      <FormMessage
        v-if="notImportedCount"
        tone="warning"
        :message="t('views.banking.syncLog.notImported', notImportedCount)"
        :actions="[
          {
            label: t('views.banking.syncLog.open'),
            to: '/banking/sync-log',
            color: 'neutral',
            variant: 'outline',
          },
        ]"
      />

      <div class="grid gap-4 sm:grid-cols-2">
        <UFormField :label="t('views.settings.banking.syncRange.from')" for="sync-banks-from">
          <AppDateField id="sync-banks-from" v-model="dateFrom" :disabled="isBusy" />
        </UFormField>
        <UFormField
          :label="t('views.settings.banking.syncRange.to')"
          for="sync-banks-to"
          :error="isRangeValid ? undefined : t('views.settings.banking.syncRange.invalid')"
        >
          <AppDateField id="sync-banks-to" v-model="dateTo" :disabled="isBusy" />
        </UFormField>
      </div>
    </form>
  </AppFormOverlay>
</template>
