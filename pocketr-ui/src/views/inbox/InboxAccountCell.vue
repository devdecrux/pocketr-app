<script setup lang="ts">
/**
 * One side (From or To) of an Inbox row, always as a select: the counter-account picker, or the row's
 * own bank account, disabled. Money in goes to the bank account, so its picker is on From.
 */
import { computed } from 'vue'
import { useI18n } from 'vue-i18n'
import AppSelect from '@/components/fields/AppSelect.vue'
import type { AppSelectOption } from '@/components/fields/selectItems'
import type { InboxItem } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import InboxCounterAccountSelect from '@/views/inbox/InboxCounterAccountSelect.vue'

const props = defineProps<{ side: 'from' | 'to'; item: InboxItem; items: AppSelectOption[] }>()

const counterAccountId = defineModel<string>({ required: true })

const { t } = useI18n()

const isPicker = computed(() => props.item.amountMinor > 0 === (props.side === 'from'))
</script>

<template>
  <InboxCounterAccountSelect v-if="isPicker" v-model="counterAccountId" :items="items" />
  <AppSelect
    v-else
    disabled
    :model-value="item.accountId"
    :items="[{ value: item.accountId, label: item.accountName }]"
    :icon="APP_ICONS.accounts"
    :title="item.accountName"
    :aria-label="t(`views.inbox.${side}`)"
  />
</template>
