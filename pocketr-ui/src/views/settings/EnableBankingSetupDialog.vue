<script setup lang="ts">
/**
 * Setup of the user's own Enable Banking app: application id, redirect URL and private key (a
 * `.pem` file). The key is only ever sent, never shown back: a configured setup says "Key
 * uploaded", and a save sends the key only when a new file was picked.
 */
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { deleteProvider, saveProvider } from '@/api/banking'
import { resolveErrorMessage } from '@/api/errors'
import FormMessage from '@/components/fields/FormMessage.vue'
import AppConfirmDialog from '@/components/overlays/AppConfirmDialog.vue'
import AppFormOverlay from '@/components/overlays/AppFormOverlay.vue'
import { ACTION_BUTTON_WIDE_CLASS } from '@/styles/button'
import type { BankProvider } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { useBankProviderLabels } from '@/views/banking/bankProviders'
import {
  buildSaveRequest,
  defaultRedirectUrl,
  MAX_PRIVATE_KEY_BYTES,
} from '@/views/settings/enableBankingSetup'

const FORM_ID = 'enable-banking-setup-form'

const open = defineModel<boolean>('open', { required: true })

const props = defineProps<{ provider: BankProvider }>()

const emit = defineEmits<{
  /** The setup was saved, or removed together with its connections. */
  changed: []
}>()

const { t } = useI18n()
const { providerName } = useBankProviderLabels()

const appRedirectUrl = defaultRedirectUrl(window.location.origin)

const applicationId = ref('')
const redirectUrl = ref('')
// Only the file is held here, never its text, and only while the dialog is open.
const pickedKeyFile = ref<File | null>(null)
const error = ref('')
const isSaving = ref(false)
const isRemoving = ref(false)
const isRemoveConfirmOpen = ref(false)

const name = computed(() => providerName(props.provider.provider))
const isConfigured = computed(() => props.provider.configured)
const hasKey = computed(() => isConfigured.value || pickedKeyFile.value !== null)
const keyActionLabel = computed(() =>
  t(
    hasKey.value
      ? 'views.settings.banking.providers.ENABLE_BANKING.setup.replaceKey'
      : 'views.settings.banking.providers.ENABLE_BANKING.setup.chooseKey',
  ),
)
// Only a file name or "Key uploaded" is ever shown; the key content never is.
const keyFieldText = computed(() => {
  if (pickedKeyFile.value) return pickedKeyFile.value.name
  return isConfigured.value
    ? t('views.settings.banking.providers.ENABLE_BANKING.setup.keyUploaded')
    : ''
})
const isBusy = computed(() => isSaving.value || isRemoving.value)
const isDirty = computed(
  () =>
    !isConfigured.value ||
    applicationId.value.trim() !== props.provider.settings.applicationId ||
    redirectUrl.value.trim() !== props.provider.settings.redirectUrl ||
    pickedKeyFile.value !== null,
)
const canSave = computed(
  () =>
    applicationId.value.trim() !== '' &&
    redirectUrl.value.trim() !== '' &&
    hasKey.value &&
    isDirty.value,
)

// Every opening starts from the stored setup; the picked key is dropped however the dialog closes.
watch(
  open,
  (isOpen) => {
    pickedKeyFile.value = null
    if (!isOpen) return
    applicationId.value = props.provider.settings.applicationId ?? ''
    redirectUrl.value = props.provider.settings.redirectUrl ?? appRedirectUrl
    error.value = ''
  },
  { immediate: true },
)

function onOpenChange(next: boolean): void {
  if (!next && isBusy.value) return
  open.value = next
}

/** A refused file leaves an earlier picked one in place; `null` goes back to the stored key. */
function onKeyPicked(file: File | null | undefined): void {
  error.value = ''
  if (file && file.size > MAX_PRIVATE_KEY_BYTES) {
    error.value = t('views.settings.banking.providers.ENABLE_BANKING.setup.keyTooLarge')
    return
  }
  pickedKeyFile.value = file ?? null
}

/** A failed save keeps the dialog open and the file picked, for another try. */
async function save(): Promise<void> {
  if (!canSave.value || isBusy.value) return
  error.value = ''
  isSaving.value = true
  try {
    let keyPem: string | null
    try {
      keyPem = (await pickedKeyFile.value?.text()) ?? null
    } catch {
      error.value = t('views.settings.banking.providers.ENABLE_BANKING.setup.keyUnreadable')
      return
    }
    await saveProvider(
      props.provider.provider,
      buildSaveRequest(
        { applicationId: applicationId.value, redirectUrl: redirectUrl.value },
        keyPem,
      ),
    )
    open.value = false
    emit('changed')
  } catch (caught: unknown) {
    error.value = resolveErrorMessage(caught, t('errors.banking.saveProvider'))
  } finally {
    isSaving.value = false
  }
}

async function remove(): Promise<void> {
  if (isBusy.value) return
  isRemoving.value = true
  error.value = ''
  try {
    await deleteProvider(props.provider.provider)
    open.value = false
    emit('changed')
  } catch (caught: unknown) {
    error.value = resolveErrorMessage(caught, t('errors.banking.removeProvider'))
  } finally {
    isRemoving.value = false
    isRemoveConfirmOpen.value = false
  }
}
</script>

<template>
  <AppFormOverlay
    :open="open"
    :title="t('views.settings.banking.providerSetup.title', { provider: name })"
    :description="t('views.settings.banking.providers.ENABLE_BANKING.setup.description')"
    :form-id="FORM_ID"
    :submit-label="t('common.actions.save')"
    @update:open="onOpenChange"
  >
    <form :id="FORM_ID" novalidate class="flex flex-col gap-4" @submit.prevent="save">
      <FormMessage v-if="error" tone="error" :message="error" />
      <FormMessage
        v-if="!appRedirectUrl"
        tone="warning"
        :message="t('views.settings.banking.providerSetup.httpsRequired', { provider: name })"
      />

      <UFormField
        name="applicationId"
        :label="t('views.settings.banking.providers.ENABLE_BANKING.setup.applicationId')"
        for="enable-banking-application-id"
      >
        <UInput
          id="enable-banking-application-id"
          v-model="applicationId"
          autocomplete="off"
          size="lg"
          class="w-full"
          :disabled="isBusy"
        />
      </UFormField>

      <UFormField
        name="redirectUrl"
        :label="t('views.settings.banking.providerSetup.redirectUrl')"
        :hint="t('views.settings.banking.providerSetup.redirectUrlHint', { provider: name })"
        for="enable-banking-redirect-url"
      >
        <UInput
          id="enable-banking-redirect-url"
          v-model="redirectUrl"
          type="url"
          autocomplete="off"
          size="lg"
          class="w-full"
          :disabled="isBusy"
        />
      </UFormField>

      <!-- Around the field, not in it: inside, the hidden file input would take over the field's label.
           `reset` lets the same file be picked again. -->
      <UFileUpload
        v-slot="{ open: openFilePicker }"
        :model-value="pickedKeyFile"
        accept=".pem,application/x-pem-file,text/plain"
        reset
        :dropzone="false"
        :disabled="isBusy"
        data-test="bank-key-input"
        @update:model-value="onKeyPicked"
      >
        <UFormField
          name="privateKey"
          :label="t('views.settings.banking.providers.ENABLE_BANKING.setup.privateKey')"
          :help="t('views.settings.banking.providers.ENABLE_BANKING.setup.privateKeyHelp')"
          for="enable-banking-private-key"
        >
          <div class="flex items-center gap-2">
            <UInput
              id="enable-banking-private-key"
              :model-value="keyFieldText"
              readonly
              size="lg"
              class="min-w-0 flex-1"
              :icon="APP_ICONS.key"
              :placeholder="t('views.settings.banking.providers.ENABLE_BANKING.setup.noKeyChosen')"
              :disabled="isBusy"
              :ui="{ trailing: 'pe-1' }"
              data-test="bank-key-field"
            >
              <template v-if="pickedKeyFile" #trailing>
                <UTooltip
                  :text="t('views.settings.banking.providers.ENABLE_BANKING.setup.removeKey')"
                >
                  <UButton
                    type="button"
                    size="sm"
                    color="error"
                    variant="link"
                    :icon="APP_ICONS.close"
                    :aria-label="
                      t('views.settings.banking.providers.ENABLE_BANKING.setup.removeKey')
                    "
                    :disabled="isBusy"
                    data-test="bank-key-clear"
                    @click="onKeyPicked(null)"
                  />
                </UTooltip>
              </template>
            </UInput>
            <UTooltip :text="keyActionLabel">
              <UButton
                type="button"
                size="xl"
                color="neutral"
                variant="outline"
                :icon="APP_ICONS.upload"
                :aria-label="keyActionLabel"
                :disabled="isBusy"
                data-test="bank-key-pick"
                @click="openFilePicker()"
              />
            </UTooltip>
          </div>
        </UFormField>
      </UFileUpload>
    </form>

    <template #footer="{ close }">
      <UButton
        v-if="isConfigured"
        type="button"
        size="xl"
        color="error"
        variant="outline"
        :icon="APP_ICONS.remove"
        :label="t('views.settings.banking.providerSetup.remove')"
        :disabled="isBusy"
        :class="[ACTION_BUTTON_WIDE_CLASS, 'max-lg:order-last lg:me-auto']"
        @click="isRemoveConfirmOpen = true"
      />
      <UButton
        color="neutral"
        variant="outline"
        size="xl"
        :label="t('common.actions.cancel')"
        :disabled="isBusy"
        :class="ACTION_BUTTON_WIDE_CLASS"
        @click="close"
      />
      <UButton
        type="submit"
        :form="FORM_ID"
        size="xl"
        :label="isSaving ? t('common.feedback.saving') : t('common.actions.save')"
        :loading="isSaving"
        :disabled="!canSave || isRemoving"
        :class="[ACTION_BUTTON_WIDE_CLASS, 'max-lg:order-first']"
      />
    </template>
  </AppFormOverlay>

  <AppConfirmDialog
    v-model:open="isRemoveConfirmOpen"
    :title="t('views.settings.banking.providerSetup.removeConfirmTitle', { provider: name })"
    :description="
      t('views.settings.banking.providerSetup.removeConfirmDescription', { provider: name })
    "
    :confirm-label="
      isRemoving
        ? t('views.settings.banking.providerSetup.removing')
        : t('views.settings.banking.providerSetup.remove')
    "
    :loading="isRemoving"
    @confirm="remove()"
  />
</template>
