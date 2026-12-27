<script setup lang="ts">
/**
 * Chooses what is imported from a connection: each bank account becomes a new Pocketr account, is
 * matched to an existing one of the same currency, or is not imported. Opens after connecting a bank
 * and any time later from Settings.
 */
import { computed, onMounted, ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { pairAccounts } from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import AppSelect from '@/components/fields/AppSelect.vue'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppFormOverlay from '@/components/overlays/AppFormOverlay.vue'
import type { BankAccountChoices } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import {
  buildPairingRequest,
  buildPairingRows,
  isPairingValid,
  pairableAccounts,
  type PairingMode,
  type PairingRow,
} from '@/views/banking/bankPairing'
import { useOwnAccounts } from '@/views/banking/useOwnAccounts'

const FORM_ID = 'pair-bank-accounts-form'

const props = defineProps<{
  choices: BankAccountChoices
  /** Offers another sign-in at the bank to share more accounts; not right after one. */
  canShareMore?: boolean
}>()

const emit = defineEmits<{ paired: []; shareMore: [] }>()

const open = defineModel<boolean>('open', { required: true })

const { t } = useI18n()
const { accounts: ownAccounts, load: loadOwnAccounts } = useOwnAccounts()

const rows = ref(
  buildPairingRows(
    props.choices.accounts,
    props.choices.bankName,
    t('views.banking.pairing.defaultAccountName'),
  ),
)
const isBusy = ref(false)
const error = ref('')

// Saving an empty list would end every import, so it is not offered.
const isValid = computed(() => rows.value.length > 0 && isPairingValid(rows.value))

const modeItems = computed(() =>
  (['new', 'existing', 'skip'] as PairingMode[]).map((mode) => ({
    value: mode,
    label: t(`views.banking.pairing.modes.${mode}`),
  })),
)

onMounted(() => {
  loadOwnAccounts().catch(() => {
    error.value = t('errors.accounts.load')
  })
})

/** Accounts offered to one row: active, of its currency, not paired elsewhere, not chosen by another row. */
function accountItems(row: PairingRow) {
  const chosenElsewhere = rows.value
    .filter((other) => other !== row && other.mode === 'existing')
    .map((other) => other.accountId)
  const excluded = new Set([...props.choices.takenAccountIds, ...chosenElsewhere])
  return pairableAccounts(ownAccounts.value, row.bankAccount.currency, excluded).map((account) => ({
    value: account.id,
    label: account.name,
    trailing: account.currency,
  }))
}

function onOpenChange(next: boolean): void {
  if (!next && isBusy.value) return
  open.value = next
}

function shareMore(): void {
  open.value = false
  emit('shareMore')
}

async function submit(): Promise<void> {
  if (!isValid.value || isBusy.value) return
  error.value = ''
  isBusy.value = true
  try {
    await pairAccounts(props.choices.connectionId, buildPairingRequest(rows.value))
    emit('paired')
    open.value = false
  } catch (caught: unknown) {
    error.value = resolveErrorMessage(caught, t('errors.banking.pair'))
  } finally {
    isBusy.value = false
  }
}
</script>

<template>
  <AppFormOverlay
    :open="open"
    size="lg"
    :title="t('views.banking.pairing.title', { name: choices.bankName })"
    :description="t('views.banking.pairing.description')"
    :form-id="FORM_ID"
    :submit-label="isBusy ? t('common.feedback.saving') : t('common.actions.save')"
    :loading="isBusy"
    :submit-disabled="!isValid"
    @update:open="onOpenChange"
  >
    <form :id="FORM_ID" novalidate class="flex flex-col gap-4" @submit.prevent="submit">
      <FormMessage v-if="error" tone="error" :message="error" />
      <FormMessage
        v-if="!rows.length"
        tone="info"
        :message="t('views.banking.pairing.noAccounts')"
      />

      <fieldset
        v-for="row in rows"
        :key="row.bankAccount.uid"
        class="flex flex-col gap-3 rounded-lg border border-default p-3"
      >
        <legend class="px-1 text-sm font-medium text-highlighted">
          {{ row.bankAccount.name ?? row.bankAccount.maskedIdentifier ?? row.bankAccount.uid }}
        </legend>
        <p class="text-xs text-muted">
          {{
            [row.bankAccount.maskedIdentifier, row.bankAccount.currency].filter(Boolean).join(' · ')
          }}
        </p>

        <FormMessage
          v-if="row.bankAccount.unavailable"
          tone="warning"
          :message="t('views.banking.pairing.unavailable')"
        />

        <AppSelect
          v-model="row.mode"
          :items="modeItems"
          :aria-label="t('views.banking.pairing.modeLabel')"
        />

        <UInput
          v-if="row.mode === 'new'"
          v-model="row.newName"
          :icon="APP_ICONS.name"
          :aria-label="t('views.banking.pairing.newName')"
          :placeholder="t('common.formHints.accountName')"
          autocomplete="off"
          size="lg"
          class="w-full"
        />
        <template v-else-if="row.mode === 'existing'">
          <AppSelect
            v-model="row.accountId"
            :items="accountItems(row)"
            :icon="APP_ICONS.accounts"
            :aria-label="t('views.banking.pairing.modes.existing')"
            :placeholder="t('common.formHints.selectAccount')"
          />
          <p v-if="!accountItems(row).length" class="text-xs text-muted">
            {{
              t('views.banking.pairing.noMatchingAccount', { currency: row.bankAccount.currency })
            }}
          </p>
        </template>
      </fieldset>

      <div v-if="canShareMore">
        <p class="text-xs text-muted">{{ t('views.banking.pairing.shareMoreHint') }}</p>
        <UButton
          variant="link"
          class="px-0"
          :label="t('views.banking.pairing.shareMore')"
          :disabled="isBusy"
          @click="shareMore"
        />
      </div>
    </form>
  </AppFormOverlay>
</template>
