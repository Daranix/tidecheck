<script setup lang="ts">
import {
  AlertCircle,
  KeyRound,
  Pencil,
  Plus,
  Search as SearchIcon,
  ShieldBan,
  ShieldCheck,
  Trash2,
  Users as UsersIcon,
} from '@lucide/vue'
import { watchDebounced } from '@vueuse/core'
import { storeToRefs } from 'pinia'
import { shallowRef, watch } from 'vue'
import { toast } from 'vue-sonner'
import { ApiError } from '@/api/client'
import type { UserView } from '@/api/types'
import PageHeader from '@/components/PageHeader.vue'
import ResetPasswordDialog from '@/components/settings/ResetPasswordDialog.vue'
import UserFormSheet from '@/components/settings/UserFormSheet.vue'
import ConfirmDeleteDialog from '@/components/shared/ConfirmDeleteDialog.vue'
import DataTableContainer from '@/components/shared/DataTableContainer.vue'
import TablePagination from '@/components/shared/TablePagination.vue'
import TableSkeleton from '@/components/shared/TableSkeleton.vue'
import TimestampCell from '@/components/shared/TimestampCell.vue'
import { useListData } from '@/composables/useListData'
import { useListQuery } from '@/composables/useListQuery'
import { Alert, AlertDescription, AlertTitle } from '@/components/ui/alert'
import { Badge } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card } from '@/components/ui/card'
import {
  Empty,
  EmptyContent,
  EmptyHeader,
  EmptyMedia,
  EmptyTitle,
} from '@/components/ui/empty'
import { Field, FieldLabel } from '@/components/ui/field'
import {
  InputGroup,
  InputGroupAddon,
  InputGroupInput,
} from '@/components/ui/input-group'
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table'
import { useTidecheckI18n } from '@/i18n'
import { useAuthStore } from '@/stores/auth'
import { useUsersStore } from '@/stores/users'

const auth = useAuthStore()
const users = useUsersStore()
const { t } = useTidecheckI18n()

const listQuery = useListQuery({ searchable: true })
const { page: listPage, pageSize: listPageSize } = listQuery
const searchInput = shallowRef(listQuery.search.value)

watch(
  () => listQuery.search.value,
  (value) => {
    if (value !== searchInput.value) searchInput.value = value
  },
)

watchDebounced(
  searchInput,
  (value) => {
    listQuery.setSearch(value)
  },
  { debounce: 250 },
)

const usersState = storeToRefs(users)
const { data, pending, error } = useListData(
  listQuery,
  {
    pageData: usersState.pageData,
    loading: usersState.loading,
    status: usersState.status,
    error: usersState.error,
    refresh: users.refresh,
    clear: users.clear,
  },
  {
    load: (params) => users.loadWithQuery(params),
  },
)

const formOpen = shallowRef(false)
const editingUser = shallowRef<UserView | null>(null)
const resetOpen = shallowRef(false)
const resetTarget = shallowRef<UserView | null>(null)
const deleteOpen = shallowRef(false)
const deleteTarget = shallowRef<UserView | null>(null)
const deleting = shallowRef(false)
const togglingId = shallowRef<string | null>(null)

function isSelf(user: UserView): boolean {
  return Boolean(auth.username && user.username === auth.username)
}

function openCreate(): void {
  editingUser.value = null
  formOpen.value = true
}

function openEdit(user: UserView): void {
  editingUser.value = user
  formOpen.value = true
}

function openReset(user: UserView): void {
  resetTarget.value = user
  resetOpen.value = true
}

function askDelete(user: UserView): void {
  deleteTarget.value = user
  deleteOpen.value = true
}

function onPageChange(nextPage: number): void {
  listQuery.setPage(nextPage)
}

function onPageSizeChange(nextSize: number): void {
  listQuery.setPageSize(nextSize)
}

async function toggleStatus(user: UserView): Promise<void> {
  if (isSelf(user)) return
  togglingId.value = user.id
  const nextStatus = user.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  try {
    await users.update(user.id, { status: nextStatus })
    toast.success(t('users.updated'))
  } catch (cause) {
    if (cause instanceof ApiError && cause.status === 409) {
      if (cause.message.toLowerCase().includes('last administrator')) {
        toast.error(t('users.errors.lastAdmin'))
      } else {
        toast.error(t('users.errors.selfModify'))
      }
    } else {
      toast.error(cause instanceof Error ? cause.message : t('users.errors.saveFailed'))
    }
  } finally {
    togglingId.value = null
  }
}

async function confirmDelete(): Promise<void> {
  if (!deleteTarget.value) return
  deleting.value = true
  try {
    await users.remove(deleteTarget.value.id)
    toast.success(t('users.deleted'))
    deleteOpen.value = false
    deleteTarget.value = null
  } catch (cause) {
    if (cause instanceof ApiError && cause.status === 409) {
      if (cause.message.toLowerCase().includes('last administrator')) {
        toast.error(t('users.errors.lastAdmin'))
      } else {
        toast.error(t('users.errors.selfDelete'))
      }
    } else {
      toast.error(cause instanceof Error ? cause.message : t('users.errors.deleteFailed'))
    }
  } finally {
    deleting.value = false
  }
}
</script>

<template>
  <div class="flex flex-col gap-6 p-6 lg:p-8">
    <PageHeader :title="t('users.title')" :description="t('users.description')">
      <template #actions>
        <Button type="button" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('users.newUser') }}
        </Button>
      </template>
    </PageHeader>

    <search>
      <div class="rounded-xl border border-border bg-card p-4">
        <Field class="max-w-md">
          <FieldLabel for="users-search" class="sr-only">{{ t('users.searchPlaceholder') }}</FieldLabel>
          <InputGroup>
            <InputGroupAddon align="inline-start">
              <SearchIcon aria-hidden="true" />
            </InputGroupAddon>
            <InputGroupInput
              id="users-search"
              v-model="searchInput"
              type="search"
              :placeholder="t('users.searchPlaceholder')"
              autocapitalize="none"
              autocorrect="off"
              spellcheck="false"
            />
          </InputGroup>
        </Field>
      </div>
    </search>

    <Alert v-if="error" variant="destructive">
      <AlertCircle aria-hidden="true" />
      <AlertTitle>{{ t('common.errorPrefix') }}</AlertTitle>
      <AlertDescription>{{ error }}</AlertDescription>
    </Alert>

    <Card v-if="pending && !data.items.length">
      <TableSkeleton :rows="5" :columns="6" />
    </Card>

    <DataTableContainer v-else-if="data.items.length" :aria-label="t('users.title')">
      <Table>
        <TableHeader>
          <TableRow>
            <TableHead>{{ t('users.username') }}</TableHead>
            <TableHead>{{ t('users.email') }}</TableHead>
            <TableHead>{{ t('users.role') }}</TableHead>
            <TableHead>{{ t('users.status') }}</TableHead>
            <TableHead>{{ t('users.authSources') }}</TableHead>
            <TableHead>{{ t('users.lastLogin') }}</TableHead>
            <TableHead class="text-right">{{ t('common.actions') }}</TableHead>
          </TableRow>
        </TableHeader>
        <TableBody>
          <TableRow v-for="user in data.items" :key="user.id">
            <TableCell class="font-mono text-xs font-medium text-foreground">
              <div class="flex flex-wrap items-center gap-2">
                <span>{{ user.username }}</span>
                <Badge v-if="isSelf(user)" variant="outline" class="text-[10px]">
                  {{ t('users.selfAccountHint') }}
                </Badge>
              </div>
            </TableCell>
            <TableCell class="font-mono text-xs text-muted-foreground">
              {{ user.email || t('common.noValue') }}
            </TableCell>
            <TableCell>
              <Badge :variant="user.role === 'ADMIN' ? 'default' : 'secondary'">
                {{ t(`users.roles.${user.role}`) }}
              </Badge>
            </TableCell>
            <TableCell>
              <Badge :variant="user.status === 'ACTIVE' ? 'outline' : 'destructive'">
                {{ t(`users.statuses.${user.status}`) }}
              </Badge>
            </TableCell>
            <TableCell>
              <div class="flex flex-wrap gap-1">
                <Badge
                  v-for="source in user.authSources"
                  :key="source"
                  variant="secondary"
                >
                  {{ t(`users.authSourceLabels.${source}`) }}
                </Badge>
                <Badge v-if="!user.hasPassword" variant="outline">
                  {{ t('users.noPassword') }}
                </Badge>
              </div>
            </TableCell>
            <TableCell class="text-xs text-muted-foreground">
              <TimestampCell v-if="user.lastLoginAt" :value="user.lastLoginAt" mode="relative" />
              <span v-else>{{ t('users.neverSignedIn') }}</span>
            </TableCell>
            <TableCell class="text-right">
              <div class="flex justify-end gap-1.5">
                <Button
                  type="button"
                  variant="ghost"
                  size="sm"
                  @click="openEdit(user)"
                >
                  <Pencil data-icon="inline-start" aria-hidden="true" />
                  {{ t('common.edit') }}
                </Button>
                <template v-if="!isSelf(user)">
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    @click="openReset(user)"
                  >
                    <KeyRound data-icon="inline-start" aria-hidden="true" />
                    {{ t('users.resetPassword') }}
                  </Button>
                  <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    :disabled="togglingId === user.id"
                    @click="toggleStatus(user)"
                  >
                    <ShieldBan
                      v-if="user.status === 'ACTIVE'"
                      data-icon="inline-start"
                      aria-hidden="true"
                    />
                    <ShieldCheck v-else data-icon="inline-start" aria-hidden="true" />
                    {{ user.status === 'ACTIVE' ? t('users.disable') : t('users.enable') }}
                  </Button>
                  <Button
                    type="button"
                    variant="ghost"
                    size="icon-sm"
                    class="text-destructive hover:text-destructive"
                    :aria-label="t('users.delete')"
                    :tooltip="t('users.delete')"
                    @click="askDelete(user)"
                  >
                    <Trash2 aria-hidden="true" />
                  </Button>
                </template>
              </div>
            </TableCell>
          </TableRow>
        </TableBody>
      </Table>
    </DataTableContainer>

    <TablePagination
      v-if="data.items.length"
      :page="listPage"
      :page-size="listPageSize"
      :total-items="data.totalItems"
      :total-pages="data.totalPages"
      @update:page="onPageChange"
      @update:page-size="onPageSizeChange"
    />

    <Empty v-else-if="!pending" class="border border-dashed border-border bg-card py-12">
      <EmptyHeader>
        <EmptyMedia variant="icon">
          <UsersIcon aria-hidden="true" />
        </EmptyMedia>
        <EmptyTitle>{{ t('users.empty') }}</EmptyTitle>
      </EmptyHeader>
      <EmptyContent>
        <Button type="button" @click="openCreate">
          <Plus data-icon="inline-start" aria-hidden="true" />
          {{ t('users.newUser') }}
        </Button>
      </EmptyContent>
    </Empty>

    <UserFormSheet v-model:open="formOpen" :user="editingUser" />
    <ResetPasswordDialog v-model:open="resetOpen" :user="resetTarget" />
    <ConfirmDeleteDialog
      v-model:open="deleteOpen"
      :title="t('users.deleteTitle')"
      :description="t('users.deleteDescription', { username: deleteTarget?.username ?? '' })"
      :confirm-label="t('users.delete')"
      :pending="deleting"
      @confirm="confirmDelete"
    />
  </div>
</template>
