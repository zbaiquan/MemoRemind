package com.zbaiquan.memoremind.nativeapp.feature.reminder

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import com.zbaiquan.memoremind.nativeapp.core.config.AppConfig
import com.zbaiquan.memoremind.nativeapp.core.util.TimeDisplay
import com.zbaiquan.memoremind.nativeapp.data.model.ReminderTask
import com.zbaiquan.memoremind.nativeapp.data.network.ApiException
import com.zbaiquan.memoremind.nativeapp.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private val StatusFilters = listOf(
    null to "全部",
    "pending" to "待提醒",
    "completed" to "已完成",
    "cancelled" to "已取消",
    "failed" to "失败",
)

private val StatusColors = mapOf(
    "pending" to Color(0xFF3D5AFE),
    "completed" to Color(0xFF4CAF50),
    "cancelled" to Color.Gray,
    "failed" to Color(0xFFE53935),
)

// internal：ReminderDetailScreen 也需要同一份状态文案映射
internal fun statusLabel(status: String): String =
    StatusFilters.find { it.first == status }?.second ?: status

private class ReminderListViewModel(private val container: AppContainer) : ViewModel() {

    data class UiState(
        val items: List<ReminderTask> = emptyList(),
        val status: String? = null,
        val page: Int = 1,
        val loading: Boolean = false,
        val refreshing: Boolean = false,
        val loadingMore: Boolean = false,
        val hasMore: Boolean = true,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    init {
        refresh()
    }

    fun setFilter(status: String?) {
        if (_state.value.status == status) return
        _state.update { it.copy(status = status, items = emptyList(), page = 1, hasMore = true, error = null) }
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            _state.update { it.copy(loading = true, refreshing = true, error = null) }
            try {
                val paged = container.reminderRepository.list(
                    status = _state.value.status,
                    page = 1,
                    pageSize = AppConfig.REMINDER_PAGE_SIZE,
                )
                _state.update {
                    it.copy(
                        items = paged.items,
                        page = 1,
                        loading = false,
                        refreshing = false,
                        hasMore = paged.hasMore,
                    )
                }
            } catch (e: ApiException) {
                _state.update { it.copy(loading = false, refreshing = false, error = e.message) }
            }
        }
    }

    fun loadMore() {
        val current = _state.value
        if (current.loading || current.loadingMore || !current.hasMore) return
        viewModelScope.launch {
            _state.update { it.copy(loadingMore = true) }
            try {
                val nextPage = current.page + 1
                val paged = container.reminderRepository.list(
                    status = current.status,
                    page = nextPage,
                    pageSize = AppConfig.REMINDER_PAGE_SIZE,
                )
                _state.update {
                    it.copy(
                        items = it.items + paged.items,
                        page = nextPage,
                        loadingMore = false,
                        hasMore = paged.hasMore,
                    )
                }
            } catch (e: ApiException) {
                _state.update { it.copy(loadingMore = false, error = e.message) }
            }
        }
    }

    fun consumeError() {
        _state.update { it.copy(error = null) }
    }
}

/** 提醒列表 Tab：状态筛选 + 分页 + 下拉刷新 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderListScreen(nav: NavHostController, container: AppContainer) {
    val vm: ReminderListViewModel = viewModel { ReminderListViewModel(container) }
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState()

    val shouldLoadMore by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val total = layoutInfo.totalItemsCount
            val lastVisible = layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 3
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) vm.loadMore()
    }

    LaunchedEffect(state.error) {
        state.error?.let {
            snackbar.showSnackbar(it)
            vm.consumeError()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = { TopAppBar(title = { Text("提醒") }) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { vm.refresh() },
            state = rememberPullToRefreshState(),
            modifier = Modifier.fillMaxSize().padding(padding),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                item {
                    StatusFilterBar(selected = state.status, onSelect = { vm.setFilter(it) })
                }
                if (state.loading && state.items.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    }
                }
                if (state.error != null && state.items.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                text = state.error ?: "加载失败",
                                color = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.height(16.dp))
                            Button(onClick = { vm.refresh() }) { Text("重试") }
                        }
                    }
                }
                if (!state.loading && state.items.isEmpty() && state.error == null) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(32.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("暂无提醒", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(state.items, key = { it.id }) { task ->
                    ReminderCard(task = task, onClick = { nav.navigate("reminder/${task.id}") })
                }
                if (state.loadingMore) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            contentAlignment = Alignment.Center,
                        ) { CircularProgressIndicator() }
                    }
                }
                if (!state.hasMore && state.items.isNotEmpty() && !state.loading && !state.loadingMore) {
                    item {
                        Text(
                            text = "没有更多了",
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusFilterBar(selected: String?, onSelect: (String?) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        StatusFilters.forEach { (value, label) ->
            FilterChip(
                selected = selected == value,
                onClick = { onSelect(value) },
                label = { Text(label) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReminderCard(task: ReminderTask, onClick: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(task.title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                TimeDisplay.friendly(task.mainRemindTime),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val statusColor = StatusColors[task.status] ?: MaterialTheme.colorScheme.primary
                AssistChip(
                    onClick = {},
                    label = { Text(statusLabel(task.status)) },
                    colors = AssistChipDefaults.assistChipColors(
                        containerColor = statusColor.copy(alpha = 0.12f),
                        labelColor = statusColor,
                    ),
                )
                if (task.preRemindTime != null) {
                    Text(
                        "提前: ${task.preRemindTime.toLocalTime()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!task.location.isNullOrBlank()) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(2.dp))
                    Text(
                        task.location,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
