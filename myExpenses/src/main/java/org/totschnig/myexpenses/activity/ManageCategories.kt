package org.totschnig.myexpenses.activity

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.view.Menu
import android.view.MenuItem
import androidx.activity.viewModels
import androidx.annotation.PluralsRes
import androidx.appcompat.view.ActionMode
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.add
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Alignment.Companion.CenterHorizontally
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.rememberNestedScrollInteropConnection
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.snackbar.Snackbar
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import org.totschnig.myexpenses.R
import org.totschnig.myexpenses.compose.AppTheme
import org.totschnig.myexpenses.compose.Category
import org.totschnig.myexpenses.compose.CategoryEdit
import org.totschnig.myexpenses.compose.CategoryMerge
import org.totschnig.myexpenses.compose.ChoiceMode
import org.totschnig.myexpenses.compose.ChoiceMode.SingleChoiceMode
import org.totschnig.myexpenses.compose.ExpansionMode
import org.totschnig.myexpenses.compose.Menu as ComposeMenu
import org.totschnig.myexpenses.compose.MenuEntry
import org.totschnig.myexpenses.compose.MenuEntry.Companion.delete
import org.totschnig.myexpenses.compose.MenuEntry.Companion.edit
import org.totschnig.myexpenses.compose.MenuEntry.Companion.select
import org.totschnig.myexpenses.compose.TypeConfiguration
import org.totschnig.myexpenses.compose.rememberMutableStateListOf
import org.totschnig.myexpenses.databinding.ActivityComposeBinding
import org.totschnig.myexpenses.db2.FLAG_NEUTRAL
import org.totschnig.myexpenses.dialog.MessageDialogFragment
import org.totschnig.myexpenses.dialog.SelectCategoryMoveTargetDialogFragment
import org.totschnig.myexpenses.dialog.SetupCategoriesConfirmDialogFragment
import org.totschnig.myexpenses.injector
import org.totschnig.myexpenses.model.ContribFeature
import org.totschnig.myexpenses.model.ContribPayload
import org.totschnig.myexpenses.model.sort.Sort
import org.totschnig.myexpenses.preference.PrefKey
import org.totschnig.myexpenses.provider.KEY_ACCOUNTID
import org.totschnig.myexpenses.provider.KEY_ICON
import org.totschnig.myexpenses.provider.KEY_LABEL
import org.totschnig.myexpenses.provider.KEY_ROWID
import org.totschnig.myexpenses.provider.KEY_TYPE
import org.totschnig.myexpenses.provider.filter.NULL_ITEM_ID
import org.totschnig.myexpenses.provider.filter.preSelected
import org.totschnig.myexpenses.util.checkMenuIcon
import org.totschnig.myexpenses.util.configureSearch
import org.totschnig.myexpenses.util.crashreporting.CrashHandler
import org.totschnig.myexpenses.util.prepareSearch
import org.totschnig.myexpenses.util.prepareSync
import org.totschnig.myexpenses.util.safeMessage
import org.totschnig.myexpenses.util.setEnabledAndVisible
import org.totschnig.myexpenses.viewmodel.LoadingState
import org.totschnig.myexpenses.viewmodel.ManageCategoriesViewModel
import org.totschnig.myexpenses.viewmodel.ManageCategoriesViewModel.DeleteResult
import org.totschnig.myexpenses.viewmodel.ManageCategoriesViewModel.DeleteResult.OperationComplete
import org.totschnig.myexpenses.viewmodel.ManageCategoriesViewModel.DeleteResult.OperationPending
import org.totschnig.myexpenses.viewmodel.ManageCategoriesViewModel.Edit
import org.totschnig.myexpenses.viewmodel.ManageCategoriesViewModel.NoShow
import org.totschnig.myexpenses.viewmodel.data.Category

class ManageCategories :
    ProtectedFragmentActivity(),
    ContribIFace {

    private var actionMode: ActionMode? = null
    private val viewModel: ManageCategoriesViewModel by viewModels()
    private lateinit var binding: ActivityComposeBinding
    private lateinit var sortDelegate: SortDelegate
    private lateinit var choiceMode: ChoiceMode
    private val parentSelectionOnTap: MutableState<Boolean> = mutableStateOf(false)

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        val action = intent.asAction
        if (action != Action.SELECT_FILTER) {
            menuInflater.inflate(R.menu.categories, menu)
            menuInflater.inflate(R.menu.sync, menu)
            val exportMenu = menu.findItem(R.id.EXPORT_COMMAND)
            exportMenu.setEnabledAndVisible(action == Action.MANAGE)
            exportMenu.title = getString(R.string.export_to_format, "QIF")
            menu.findItem(R.id.TOGGLE_PARENT_CATEGORY_SELECTION_ON_TAP).setEnabledAndVisible(
                action == Action.SELECT_MAPPING
            )
            menu.findItem(R.id.TYPE_FILTER_COMMAND).isChecked = viewModel.typeFilter != null
        }
        menuInflater.inflate(R.menu.search, menu)
        configureSearch(this, menu, callback = ::onQueryTextChange)
        super.onCreateOptionsMenu(menu)
        return true
    }

    private fun onQueryTextChange(newText: String): Boolean {
        viewModel.filter = newText
        return true
    }

    override fun onPrepareOptionsMenu(menu: Menu): Boolean {
        sortDelegate.onPrepareOptionsMenu(menu)
        if (intent.asAction != Action.SELECT_FILTER) {
            menu.findItem(R.id.TOGGLE_PARENT_CATEGORY_SELECTION_ON_TAP)?.let {
                it.isChecked = parentSelectionOnTap.value
            }
            menu.findItem(R.id.TYPE_FILTER_COMMAND)?.let {
                checkMenuIcon(it, R.drawable.ic_filter)
            }
        }
        menu.prepareSearch(viewModel.filter)
        menu.prepareSync(this)
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem) =
        if (sortDelegate.onOptionsItemSelected(item)) {
            invalidateOptionsMenu()
            viewModel.setSortOrder(sortDelegate.currentSortOrder)
            true
        } else if (item.itemId == Menu.NONE) {
            when (item.groupId) {
                R.id.SYNC_COMMAND_EXPORT -> viewModel.syncCatsExport(item.title.toString())
                R.id.SYNC_COMMAND_IMPORT -> viewModel.syncCatsImport(item.title.toString())
            }
            true
        } else {
            super.onOptionsItemSelected(item)
        }

    override val fabDescription: Int?
        get() {
            val action = intent.asAction
            return if (action == Action.SELECT_MAPPING || action == Action.MANAGE) {
                R.string.menu_create_main_cat
            } else {
                null
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        val action = intent.asAction
        super.onCreate(savedInstanceState)
        binding = ActivityComposeBinding.inflate(layoutInflater)
        floatingActionButton = binding.fab.CREATECOMMAND
        setContentView(binding.root)
        setupToolbar(true)
        injector.inject(viewModel)
        val (helpVariant, title) = when (action) {
            Action.MANAGE ->
                HELP_VARIANT_MANGE to R.string.pref_manage_categories_title

            Action.SELECT_FILTER ->
                HELP_VARIANT_SELECT_FILTER to R.string.search_category

            Action.SELECT_MAPPING ->
                HELP_VARIANT_SELECT_MAPPING to R.string.select_category
        }
        setHelpVariant(helpVariant, true)
        if (title != 0) supportActionBar!!.setTitle(title)
        floatingActionButton.isVisible = action != Action.SELECT_FILTER
        sortDelegate = SortDelegate(
            defaultSortOrder = viewModel.defaultSort,
            prefKey = PrefKey.SORT_ORDER_CATEGORIES,
            options = arrayOf(Sort.LABEL, Sort.USAGES, Sort.LAST_USED),
            prefHandler = prefHandler
        )
        parentSelectionOnTap.value = prefHandler.getBoolean(
            PrefKey.PARENT_CATEGORY_SELECTION_ON_TAP,
            false
        )
        viewModel.setSortOrder(sortDelegate.currentSortOrder)
        observeResults()
        val preSelected = this.preSelected
        supportFragmentManager.setFragmentResultListener(
            SetupCategoriesConfirmDialogFragment.IMPORT_OK,
            this
        ) { _, _ ->
            showSnackBarIndefinite(R.string.menu_categories_setup_default)
            viewModel.importCats()
        }
        binding.composeView.setContent {
            AppTheme {
                ManageCategoriesContent(action, preSelected)
            }
        }
    }

    @Composable
    private fun ManageCategoriesContent(action: Action, preSelected: List<Long>?) {
        val selectionState = rememberMutableStateListOf(preSelected ?: emptyList())
        choiceMode = rememberChoiceMode(action, selectionState)
        CategoryDialogs()

        val state = viewModel.categoryTree.collectAsState().value
        LaunchedEffect(state) {
            finishActionMode()
        }
        val typeFlags = viewModel.typeFilterLiveData.observeAsState(null).value
        Column(modifier = Modifier.fillMaxSize()) {
            if (typeFlags != null) {
                TypeConfiguration(
                    modifier = Modifier.align(CenterHorizontally),
                    typeFlags = typeFlags,
                    onCheckedChange = { viewModel.typeFilter = it }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
            ) {
                when (state) {
                    LoadingState.Loading -> CircularProgressIndicator(
                        modifier = Modifier
                            .size(96.dp)
                            .align(Alignment.Center)
                    )

                    is LoadingState.Empty -> EmptyCategoriesPlaceholder(
                        hasUnfiltered = state.hasUnfiltered,
                        modifier = Modifier.align(Alignment.Center)
                    )

                    is LoadingState.Data -> CategoryTreeContent(
                        data = state.data,
                        action = action,
                        preSelected = preSelected,
                        selectionState = selectionState
                    )
                }
            }
        }
    }

    @Composable
    private fun rememberChoiceMode(
        action: Action,
        selectionState: SnapshotStateList<Long>
    ): ChoiceMode = when (action) {
        Action.SELECT_MAPPING -> {
            val selectionStateForMapping: MutableState<Category?> = remember {
                mutableStateOf(null)
            }
            LaunchedEffect(selectionStateForMapping.value) {
                selectionStateForMapping.value?.let(::handleSingleSelection)
            }
            SingleChoiceMode(selectionStateForMapping, parentSelectionOnTap.value)
        }

        Action.MANAGE, Action.SELECT_FILTER -> ChoiceMode.MultiChoiceMode(selectionState, true)
    }

    @Composable
    private fun CategoryDialogs() {
        when (val dialogState = viewModel.dialogState) {
            is Edit -> {
                val categoryState = viewModel.categoryTreeForSelect.collectAsState(
                    initial = LoadingState.Loading
                ).value
                if (categoryState !is LoadingState.Result) return
                val categories = (categoryState as? LoadingState.Data)?.data?.flatten().orEmpty()
                CategoryEdit(
                    dialogState = dialogState,
                    categories = categories,
                    onDismissRequest = { viewModel.dialogState = NoShow },
                    onSave = { label, icon, typeFlags, parentId ->
                        saveCategoryWithContribCheck(categories, label, icon, typeFlags, parentId)
                    }
                )
            }

            is ManageCategoriesViewModel.Merge -> CategoryMerge(
                dialogState = dialogState,
                onDismissRequest = { viewModel.dialogState = NoShow },
                onMerge = viewModel::mergeCategories
            )

            NoShow -> {}
        }
    }

    @Composable
    private fun EmptyCategoriesPlaceholder(
        hasUnfiltered: Boolean,
        modifier: Modifier = Modifier
    ) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalAlignment = CenterHorizontally
        ) {
            Text(text = stringResource(id = R.string.no_categories))
            if (!hasUnfiltered) {
                Button(onClick = { checkImportableCategories() }) {
                    Column(horizontalAlignment = CenterHorizontally) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null)
                        Text(text = stringResource(R.string.menu_categories_setup_default))
                    }
                }
            }
        }
    }

    @Composable
    private fun CategoryTreeContent(
        data: Category,
        action: Action,
        preSelected: List<Long>?,
        selectionState: SnapshotStateList<Long>
    ) {
        LaunchedEffect(selectionState.size) {
            if (selectionState.isNotEmpty()) {
                startActionMode(selectionState)
                updateActionModeTitle(selectionState.size)
            } else {
                finishActionMode()
            }
        }
        val preExpanded = remember {
            if (preSelected?.isEmpty() == false) {
                data.getExpandedForSelected(preSelected)
            } else {
                emptyList()
            }
        }
        val nestedScrollInterop = rememberNestedScrollInteropConnection()
        val displayedCategory = if (action == Action.SELECT_FILTER) {
            data.withUnmappedChild(stringResource(id = R.string.unmapped))
        } else {
            data
        }
        Category(
            modifier = Modifier.nestedScroll(nestedScrollInterop),
            category = displayedCategory,
            expansionMode = ExpansionMode.DefaultCollapsed(
                rememberMutableStateListOf(preExpanded)
            ),
            menuGenerator = remember(action) {
                if (action == Action.SELECT_FILTER) {
                    { null }
                } else {
                    ::buildCategoryMenu
                }
            },
            choiceMode = choiceMode,
            contentPadding = WindowInsets.navigationBars
                .add(
                    WindowInsets(
                        bottom = dimensionResource(R.dimen.fab_related_bottom_padding)
                    )
                )
                .asPaddingValues()
        )
    }

    private fun Category.withUnmappedChild(unmappedLabel: String) = copy(
        children = buildList {
            add(Category(id = NULL_ITEM_ID, label = unmappedLabel, level = 1))
            addAll(children)
        }
    )

    private fun buildCategoryMenu(cat: Category): ComposeMenu {
        val sgm = choiceMode as? SingleChoiceMode
        return listOfNotNull(
            if (sgm?.selectParentOnClick == false) {
                select("SELECT_CATEGORY") { doSingleSelection(cat) }
            } else {
                null
            },
            edit("EDIT_CATEGORY") { editCat(cat) },
            delete("DELETE_CATEGORY") { deleteCategory(cat) },
            MenuEntry(
                label = R.string.subcategory,
                command = "CREATE_SUBCATEGORY",
                icon = Icons.Filled.Add
            ) { createCat(cat) },
            MenuEntry(
                label = R.string.menu_move,
                command = "MOVE_CATEGORY",
                icon = myiconpack.ArrowsAlt
            ) { showMoveTargetDialog(cat) }
        )
    }

    private fun deleteCategory(cat: Category) {
        val protection = protectionInfo
        if (protection != null && cat.flatten().any { it.id == protection.id }) {
            val resId = if (protection.isTemplate) {
                R.plurals.not_deletable_mapped_templates
            } else {
                R.plurals.not_deletable_mapped_transactions
            }
            showSnackBar(resources.getQuantityString(resId, 1, 1))
            return
        }
        if (checkDefaultTransferCategory(listOf(cat))) {
            viewModel.deleteCategories(listOf(cat))
        }
    }

    private fun handleSingleSelection(category: Category) {
        if (category.level > 2) {
            contribFeatureRequested(
                ContribFeature.CATEGORY_TREE,
                ContribPayload.CategoryTree(R.id.SELECT_COMMAND, category = category)
            )
        } else {
            doSingleSelection(category)
        }
    }

    private fun saveCategoryWithContribCheck(
        categories: List<Category>,
        label: String,
        icon: String?,
        typeFlags: Byte,
        parentId: Long?
    ) {
        val parent = categories.find { it.id == parentId }
        if (parent != null && parent.level > 1) {
            contribFeatureRequested(
                ContribFeature.CATEGORY_TREE,
                ContribPayload.CategoryTree(
                    R.id.CREATE_SUB_COMMAND_DO,
                    saveParams = ContribPayload.SaveCategoryParams(
                        label,
                        icon,
                        typeFlags,
                        parentId
                    )
                )
            )
        } else {
            viewModel.saveCategory(label, icon, typeFlags, parentId)
        }
    }

    /**
     * @return true if default transfer category is not contained in any of the passed in category
     * trees
     */
    private fun checkDefaultTransferCategory(categories: Collection<Category>): Boolean {
        val defaultTransferCategory = prefHandler.defaultTransferCategory
        return categories.firstNotNullOfOrNull { cat ->
            cat.flatten().find { it.id == defaultTransferCategory }
        }?.also {
            showSnackBar(
                getString(
                    R.string.warning_delete_default_transfer_category,
                    it.path
                )
            )
        } == null
    }

    private fun doSingleSelection(category: Category) {
        val intent = Intent().apply {
            putExtra(KEY_ACCOUNTID, intent.getLongExtra(KEY_ACCOUNTID, 0))
            putExtra(KEY_ROWID, category.id)
            putExtra(KEY_LABEL, category.path)
            putExtra(KEY_ICON, category.icon)
            putExtra(KEY_TYPE, category.typeFlags)
        }
        setResult(RESULT_OK, intent)
        finish()
    }

    fun doMultiSelection() {
        val selected = (choiceMode as ChoiceMode.MultiChoiceMode).selectionState
        if (selected.size > 1 && selected.contains(NULL_ITEM_ID)) {
            showSnackBar(R.string.unmapped_filter_only_single)
            return
        }
        val data = viewModel.categoryTree.value as? LoadingState.Data ?: run {
            CrashHandler.report(
                IllegalStateException(
                    "called doMultiSelection without data, found ${viewModel.categoryTree.value::class.simpleName}"
                )
            )
            return
        }
        val label = data.data.flatten()
            .filter { selected.contains(it.id) }
            .joinToString(separator = ",") { it.label }
        setResult(
            RESULT_FIRST_USER,
            Intent().apply {
                putExtra(KEY_ROWID, selected.toLongArray())
                putExtra(KEY_LABEL, label)
            }
        )
        finish()
    }

    private fun showMoveTargetDialog(category: Category) {
        SelectCategoryMoveTargetDialogFragment.newInstance(category)
            .show(supportFragmentManager, "SELECT_TARGET")
    }

    private fun finishActionMode() {
        actionMode?.finish()
    }

    private fun updateActionModeTitle(size: Int) {
        actionMode?.title = size.toString()
    }

    private fun selectedCategories(selectionState: SnapshotStateList<Long>) =
        (viewModel.categoryTree.value as? LoadingState.Data)?.let { state ->
            state.data.flatten().filter { selectionState.contains(it.id) }
        }

    private fun startActionMode(selectionState: SnapshotStateList<Long>) {
        if (actionMode != null) {
            actionMode?.invalidate()
            return
        }
        actionMode = startSupportActionMode(createActionModeCallback(selectionState))
    }

    private fun createActionModeCallback(selectionState: SnapshotStateList<Long>) =
        object : ActionMode.Callback {
            override fun onCreateActionMode(
                mode: ActionMode,
                menu: Menu
            ): Boolean {
                when (intent.asAction) {
                    Action.MANAGE -> {
                        menu.add(
                            Menu.NONE,
                            R.id.DELETE_COMMAND,
                            0,
                            R.string.menu_delete
                        ).setIcon(R.drawable.ic_menu_delete)
                        menu.add(
                            Menu.NONE,
                            R.id.MERGE_COMMAND,
                            0,
                            R.string.menu_merge
                        ).setIcon(R.drawable.ic_menu_split_transaction)
                    }

                    Action.SELECT_FILTER -> {
                        menu.add(
                            Menu.NONE,
                            R.id.SELECT_COMMAND,
                            0,
                            R.string.menu_select
                        ).setIcon(R.drawable.ic_menu_done)
                    }

                    Action.SELECT_MAPPING -> {}
                }
                return true
            }

            override fun onPrepareActionMode(
                mode: ActionMode,
                menu: Menu
            ): Boolean {
                menu.findItem(R.id.MERGE_COMMAND)?.isVisible =
                    selectedCategories(selectionState)?.let { list ->
                        list.size >= 2 && list.all { it.typeFlags == list.first().typeFlags }
                    } == true
                return true
            }

            override fun onActionItemClicked(
                mode: ActionMode,
                item: MenuItem
            ): Boolean = when (item.itemId) {
                R.id.DELETE_COMMAND -> {
                    selectedCategories(selectionState)?.let { list ->
                        if (checkDefaultTransferCategory(list)) {
                            viewModel.deleteCategories(list)
                        }
                    }
                    true
                }

                R.id.SELECT_COMMAND -> {
                    doMultiSelection()
                    true
                }

                R.id.MERGE_COMMAND -> {
                    selectedCategories(selectionState)?.let { list ->
                        viewModel.dialogState = ManageCategoriesViewModel.Merge(list)
                    }
                    true
                }

                else -> false
            }

            override fun onDestroyActionMode(mode: ActionMode) {
                actionMode = null
                selectionState.clear()
            }
        }

    private fun MutableList<String>.mapToMessage(quantity: Int, @PluralsRes resId: Int) {
        if (quantity > 0) {
            add(
                resources.getQuantityString(
                    resId,
                    quantity,
                    quantity
                )
            )
        }
    }

    private val dismissCallback = object : Snackbar.Callback() {
        override fun onDismissed(
            transientBottomBar: Snackbar,
            event: Int
        ) {
            if (event == DISMISS_EVENT_SWIPE || event == DISMISS_EVENT_ACTION ||
                event == DISMISS_EVENT_TIMEOUT
            ) {
                viewModel.messageShown()
            }
        }
    }

    private fun <T : Any> Flow<T?>.collectWhileStarted(action: (T) -> Unit) {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                filterNotNull().collect(action)
            }
        }
    }

    private fun observeResults() {
        viewModel.moveResult.collectWhileStarted(::handleMoveResult)
        viewModel.deleteResult.collectWhileStarted(::handleDeleteResult)
        viewModel.exportResult.collectWhileStarted(::handleExportResult)
        viewModel.importResult.collectWhileStarted(::handleImportResult)
        viewModel.syncResult.collectWhileStarted { showSnackBar(it, callback = dismissCallback) }
        viewModel.mergeResult.collectWhileStarted {
            finishActionMode()
            viewModel.messageShown()
        }
    }

    private fun handleMoveResult(success: Boolean) {
        showDismissibleSnackBar(
            if (success) R.string.move_category_success else R.string.move_category_failure,
            dismissCallback
        )
    }

    private fun handleDeleteResult(result: Result<DeleteResult>) {
        result.onSuccess { deleteResult ->
            when (deleteResult) {
                is OperationComplete -> handleDeleteComplete(deleteResult)
                is OperationPending -> handleDeletePending(deleteResult)
            }
        }.onFailure {
            showDeleteFailureFeedback(it.message, dismissCallback)
        }
    }

    private fun handleDeleteComplete(deleteResult: OperationComplete) {
        finishActionMode()
        //noinspection BuildListAdds
        val messages = buildList {
            mapToMessage(deleteResult.deleted, R.plurals.delete_success)
            mapToMessage(
                deleteResult.mappedToTransactions,
                R.plurals.not_deletable_mapped_transactions
            )
            mapToMessage(
                deleteResult.mappedToTemplates,
                R.plurals.not_deletable_mapped_templates
            )
        }
        showDismissibleSnackBar(messages.joinToString(" "), dismissCallback)
    }

    private fun handleDeletePending(deleteResult: OperationPending) {
        val messages = buildList {
            mapToMessage(deleteResult.hasDescendants, R.plurals.warning_delete_main_category)
            if (deleteResult.mappedToBudgets > 0) {
                add(getString(R.string.warning_delete_category_with_budget))
            }
            add(getString(R.string.continue_confirmation))
        }
        val labels = deleteResult.categories.joinToString { it.label }
        MessageDialogFragment.newInstance(
            getString(R.string.dialog_title_warning_delete_category) + " ($labels)",
            messages.joinToString(" "),
            MessageDialogFragment.Button(
                R.string.response_yes,
                R.id.DELETE_COMMAND_DO,
                deleteResult.categories.map { it.id }.toTypedArray()
            ),
            null,
            MessageDialogFragment.Button(
                R.string.response_no,
                R.id.CANCEL_CALLBACK_COMMAND,
                null
            )
        ).show(supportFragmentManager, "DELETE_CATEGORY")
        viewModel.messageShown()
    }

    private fun handleExportResult(result: Result<Pair<Uri, String>>) {
        result.onSuccess { (uri, filename) ->
            updateDismissibleSnackBar(getString(R.string.export_sdcard_success, filename))
            if (prefHandler.getBoolean(PrefKey.PERFORM_SHARE, false)) {
                baseViewModel.share(
                    this,
                    listOf(uri),
                    prefHandler.requireString(PrefKey.SHARE_TARGET, "").trim(),
                    "text/qif"
                )
            }
        }.onFailure {
            updateDismissibleSnackBar(it.safeMessage)
        }
    }

    private fun handleImportResult(result: Pair<Int, Int>) {
        val (imported, iconsUpdated) = result
        val messages = buildList {
            mapToMessage(imported, R.plurals.import_categories_result)
            mapToMessage(iconsUpdated, R.plurals.import_categories_icons_updated)
        }.ifEmpty {
            listOf(resources.getQuantityString(R.plurals.import_categories_result, 0, 0))
        }
        showDismissibleSnackBar(messages.joinToString(separator = " "), dismissCallback)
    }

    override val fabActionName = "CREATE_CATEGORY"

    override fun onFabClicked() {
        super.onFabClicked()
        createCat(null)
    }

    override fun dispatchCommand(command: Int, tag: Any?) =
        super.dispatchCommand(command, tag) || when (command) {
            R.id.CANCEL_CALLBACK_COMMAND -> {
                finishActionMode()
                true
            }

            R.id.DELETE_COMMAND_DO -> {
                showSnackBarIndefinite(R.string.progress_dialog_deleting)
                @Suppress("UNCHECKED_CAST")
                viewModel.deleteCategoriesDo((tag as Array<Long>).toList())
                true
            }

            R.id.SETUP_CATEGORIES_DEFAULT_COMMAND -> {
                checkImportableCategories()
                true
            }

            R.id.EXPORT_CATEGORIES_COMMAND_ISO88591 -> {
                exportCats("ISO-8859-1")
                true
            }

            R.id.EXPORT_CATEGORIES_COMMAND_UTF8 -> {
                exportCats("UTF-8")
                true
            }

            R.id.TOGGLE_PARENT_CATEGORY_SELECTION_ON_TAP -> {
                val value = tag as Boolean
                parentSelectionOnTap.value = value
                prefHandler.putBoolean(PrefKey.PARENT_CATEGORY_SELECTION_ON_TAP, value)
                true
            }

            R.id.TYPE_FILTER_COMMAND -> {
                viewModel.toggleTypeFilterIsShown()
                invalidateOptionsMenu()
                true
            }

            else -> false
        }

    private val protectionInfo: ProtectionInfo?
        get() = intent.getParcelableExtra(KEY_PROTECTION_INFO)

    private fun checkImportableCategories() {
        viewModel.checkImportableCategories().observe(this) {
            SetupCategoriesConfirmDialogFragment.newInstance(it).show(
                supportFragmentManager,
                "CONFIRM"
            )
        }
    }

    private fun exportCats(encoding: String) {
        showDismissibleSnackBar(getString(R.string.export_to_format, "QIF"), dismissCallback)
        viewModel.exportCats(encoding)
    }

    /**
     * presents AlertDialog for adding a new category
     * if label is already used, shows an error
     */
    private fun createCat(parent: Category?) {
        viewModel.dialogState = Edit(
            parent = parent,
            category = if (parent == null) {
                Category(
                    typeFlags = viewModel.typeFilter ?: FLAG_NEUTRAL
                )
            } else {
                null
            }
        )
    }

    /**
     * presents AlertDialog for editing an existing category
     */
    private fun editCat(category: Category) {
        viewModel.dialogState =
            Edit(category = category)
    }

    override fun contribFeatureCalled(feature: ContribFeature, tag: ContribPayload?) {
        if (feature != ContribFeature.CATEGORY_TREE || tag !is ContribPayload.CategoryTree) return
        when (tag.command) {
            R.id.CREATE_SUB_COMMAND -> tag.category?.let { createCat(it) }

            R.id.CREATE_SUB_COMMAND_DO ->
                tag.saveParams?.let { (label, icon, typeFlags, parentId) ->
                    viewModel.saveCategory(label, icon, typeFlags, parentId)
                }

            R.id.SELECT_COMMAND -> tag.category?.let { doSingleSelection(it) }
        }
    }

    companion object {
        const val KEY_PROTECTION_INFO = "protection_info"
    }

    @Parcelize
    data class ProtectionInfo(val id: Long, val isTemplate: Boolean) : Parcelable
}
