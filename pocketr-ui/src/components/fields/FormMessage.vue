<script setup lang="ts">
/**
 * Form-level message shared by every form (sign in, registration, settings).
 * Errors are announced assertively (`role="alert"`); warnings, successes and notices politely (`role="status"`).
 * Other `UAlert` props, such as `actions`, pass through.
 */
import { computed } from 'vue'
import { APP_ICONS } from '@/utils/appearance/appIcons'

type FormMessageTone = 'error' | 'warning' | 'success' | 'info'

const props = defineProps<{ tone: FormMessageTone; message: string }>()

const toneIcons: Record<FormMessageTone, string> = {
  error: 'i-lucide-circle-alert',
  warning: 'i-lucide-triangle-alert',
  success: 'i-lucide-circle-check',
  info: APP_ICONS.info,
}

const toneText: Record<FormMessageTone, string | false> = {
  error: false,
  warning: 'text-(color:--pocketr-warning-fg)',
  success: 'text-(color:--pocketr-success-fg)',
  info: false,
}

const isError = computed(() => props.tone === 'error')
</script>

<template>
  <UAlert
    :role="isError ? 'alert' : 'status'"
    :color="props.tone"
    variant="subtle"
    :icon="toneIcons[props.tone]"
    :title="props.message"
    :ui="{
      root: ['items-center gap-2.5 px-3.5 py-3', toneText[props.tone]],
      icon: 'size-4',
      title: 'text-sm wrap-anywhere',
    }"
  />
</template>
