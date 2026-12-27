<script setup lang="ts">
/** Picks the account on the other side of an imported transaction. */
import { useI18n } from 'vue-i18n'
import AppSelect from '@/components/fields/AppSelect.vue'
import type { AppSelectOption } from '@/components/fields/selectItems'
import { APP_ICONS } from '@/utils/appearance/appIcons'

defineProps<{ modelValue: string; items: AppSelectOption[] }>()

const emit = defineEmits<{ 'update:modelValue': [value: string] }>()

const { t } = useI18n()
</script>

<template>
  <AppSelect
    :model-value="modelValue"
    :items="items"
    :icon="APP_ICONS.accounts"
    :placeholder="t('common.formHints.selectAccount')"
    :aria-label="t('views.inbox.counterAccount')"
    @update:model-value="emit('update:modelValue', String($event ?? ''))"
  />
</template>
