<script setup lang="ts">
/** One side (From or To) of an Inbox row: the bank account's name, or the counter-account picker. */
import type { AppSelectOption } from '@/components/fields/selectItems'
import InboxCounterAccountSelect from '@/views/inbox/InboxCounterAccountSelect.vue'

defineProps<{ isPicker: boolean; accountName: string; items: AppSelectOption[] }>()

const counterAccountId = defineModel<string>({ required: true })
</script>

<template>
  <InboxCounterAccountSelect v-if="isPicker" v-model="counterAccountId" :items="items" />
  <span v-else class="block truncate text-muted" :title="accountName">{{ accountName }}</span>
</template>
