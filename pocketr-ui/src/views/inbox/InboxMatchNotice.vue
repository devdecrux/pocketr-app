<script setup lang="ts">
/** Says that the user may already have entered this transaction by hand and offers to link the two. */
import { useI18n } from 'vue-i18n'
import type { InboxMatch } from '@/types/banking'
import { APP_ICONS } from '@/utils/appearance/appIcons'
import { formatIsoDate } from '@/utils/dates'

defineProps<{
  match: InboxMatch
  disabled: boolean
}>()

const emit = defineEmits<{ link: [] }>()

const { t } = useI18n()
</script>

<template>
  <p class="flex items-start gap-1.5">
    <UIcon :name="APP_ICONS.info" class="mt-0.5 size-4 shrink-0" aria-hidden="true" />
    <!-- Table cells set nowrap; the text has to wrap there too, even inside a long word. -->
    <span class="wrap-anywhere whitespace-normal">
      {{
        t(match.description.trim() ? 'views.inbox.matchNoticeNamed' : 'views.inbox.matchNotice', {
          description: match.description,
          date: formatIsoDate(match.txnDate),
        })
      }}
      <UButton
        size="sm"
        variant="link"
        :label="t('views.inbox.link')"
        :disabled="disabled"
        class="p-0"
        @click="emit('link')"
      />
    </span>
  </p>
</template>
