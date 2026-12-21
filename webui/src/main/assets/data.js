const dateMode = {
  date: 1,
  dateTime: 2,
  bookingValue: 3
};

const iconPaths = {
  edit: 'M14.06 9.02l.92.92L5.92 19H5v-.92l9.06-9.06M17.66 3c-.25 0-.51.1-.7.29l-1.83 1.83 3.75 3.75 1.83-1.83a.996.996 0 0 0 0-1.41l-2.34-2.34c-.2-.2-.45-.29-.71-.29zm-3.6 3.19L3 17.25V21h3.75L17.81 9.94l-3.75-3.75z',
  content_copy: 'M16 1H4c-1.1 0-2 .9-2 2v14h2V3h12V1zm3 4H8c-1.1 0-2 .9-2 2v14c0 1.1.9 2 2 2h11c1.1 0 2-.9 2-2V7c0-1.1-.9-2-2-2zm0 16H8V7h11v14z',
  delete: 'M16 9v10H8V9h8m-1.5-6h-5l-1 1H5v2h14V4h-3.5l-1-1zM18 7H6v12c0 1.1.9 2 2 2h8c1.1 0 2-.9 2-2V7z'
};

document.addEventListener('alpine:init', () => {
    document.title = messages.app_name + " " + messages.title_webui
    let date = new Date();
    let dateFormatted = formatDate(date);
    let categoryTreeDepth = ${category_tree_depth};
    Alpine.data('modelData', () => ({
        messages: messages,
        loading: false,
        menuOpen: false,
        id: 0,
        signum: false,
        amount: '',
        date: dateFormatted,
        valueDate: dateFormatted,
        time: formatTime(date),
        party: null,
        account: 0,
        comment: '',
        categoryTreeDepth: categoryTreeDepth,
        categoryPath: Array.from(Array(categoryTreeDepth), () => { return { id: 0 }; }),
        selectedTags: [],
        method: null,
        number: '',
        resultText: '',
        resultCode: 0,
        data: ${data},
        transactions: [],
        activeTransaction: null,
        async loadTransaction(transaction) {
            this.signum = transaction.amount > 0 ? true : false;
            this.amount = Math.abs(transaction.amount);
            this.party = transaction.party;
            this.comment = transaction.comment;
            this.number = transaction.number;
            this.date = transaction.date;
            this.time = transaction.time;
            this.valueDate = transaction.valueDate;
            if (transaction.category > 0) {
                let newPath = this.pathFromTerminalNode(transaction.category)
                let lastIndex = newPath.length - 1
                for (let index = lastIndex; index >= 0; index--) {
                    this.categoryPath[lastIndex - index].id = newPath[index].id;
                    await this.$nextTick();
                }
            } else {
                this.resetCategory();
            }
            this.selectedTags = transaction.tags;
            this.method = transaction.method
        },
        submitForm() {
            let data = {
                id: this.id,
                account: this.account,
                amount: this.signum ? this.amount : -this.amount,
                date: this.date,
                time: this.currentDateMode == dateMode.dateTime ? this.time : null,
                valueDate: this.valueDate,
                party: this.party,
                category: this.terminalNodeFromPath(this.categoryPath),
                tags: this.selectedTags,
                comment: this.comment,
                method: this.method,
                number: this.number
            }
            let invalidFields = [];
            if (data.date == '') {
                invalidFields.push(this.currentDateMode == dateMode.bookingValue ? messages.booking_date : messages.date)
            }
            if (this.currentDateMode == dateMode.dateTime && data.time == '') {
                invalidFields.push(messages.time)
            }
            if (this.currentDateMode == dateMode.bookingValue && data.valueDate == '') {
                invalidFields.push(messages.value_date)
            }
            if (invalidFields.length > 0) {
                this.errorHandler(Error(messages.validate_error_not_empty + ": " + invalidFields.join(', ')));
                return;
            }

            let uri = "/transactions" + (this.id == 0 ? "" : ("/" + this.id))
            let method = this.id == 0 ? "POST" : "PUT"
            fetch(uri, {
                headers: {
                    'Content-Type': 'application/json'
                },
                method: method,
                body: JSON.stringify(data)
            }).then(response => {
                this.resultCode = response.status
                if (!response.ok) {
                    throw Error(response.statusText);
                }
                response.text().then(text => this.resultText = text)
                this.loadTransactions();
            }).catch((error) => { this.errorHandler(error); });
        },
        reset() {
            if (confirm(messages.dialog_confirm_discard_changes)) {
                let now = new Date();
                let dateFormatted = formatDate(now);
                this.id = 0;
                this.amount = '';
                this.date = dateFormatted;
                this.valueDate = dateFormatted;
                this.time = formatTime(now);
                this.party = null;
                this.comment = '';
                this.resetCategory();
                this.selectedTags = [];
                this.method = null;
                this.number = '';
                this.resultText = '';
                this.resultCode = 0;
            }
        },
        get accountType() {
            return this.data.accounts.find(item => item.id == this.account).type
        },
        get currentDateMode() {
            if (!(this.accountType == "CASH")) {
              if (${withValueDate}) {
                return dateMode.bookingValue;
              }
            }
            return ${withTime} ? dateMode.dateTime : dateMode.date;
        },
        get showTime() {
            return this.currentDateMode == dateMode.dateTime;
        },
        get showValueDate() {
            return this.currentDateMode == dateMode.bookingValue;
        },
        get dateRowLabel() {
            switch(this.currentDateMode) {
              case dateMode.date: return messages.date;
              case dateMode.dateTime: return messages.date + " / " + messages.time;
              case dateMode.bookingValue: return messages.booking_date + " / " + messages.value_date;
            }
        },
        get accountCurrency() {
            return this.data.accounts.find(item => item.id == this.account).currency;
        },
        get accountLabel() {
            return this.data.accounts.find(item => item.id == this.account).label;
        },
        get methodsForTypes() {
            return this.data.methods.filter(item => item.accountTypes.includes(this.accountType) && (item.type == 0 || item.type == (this.signum ? 1 : -1)));
        },
        get isMethodNumbered() {
            return this.method != null && Boolean(this.data.methods.find(item => item.id == this.method)?.isNumbered);
        },
        get submitSubtitle() {
            return '(' + (this.id == 0 ? messages.menu_create_transaction : messages.menu_edit_transaction) + ')';
        },
        isTransactionActive(item) {
            return this.activeTransaction == item || (this.activeTransaction == null && item.id == this.id);
        },
        transferIndicator(item) {
            return item.transferPeer != undefined ? (item.amount > 0 ? '← ' : '→ ') : '';
        },
        formatTags(item) {
            return item.tagLabels.join(', ');
        },
        toggleMenu(event, menuEl, item) {
            if (!this.menuOpen) {
                positionPopup(event, menuEl);
                this.activeTransaction = item;
            }
            this.menuOpen = !this.menuOpen;
        },
        closeMenu() {
            this.menuOpen = false;
            this.activeTransaction = null;
        },
        isMenuItemVisible(item) {
            return !item.requiresEdit || this.isEditable(this.activeTransaction);
        },
        selectMenuItem(menuId) {
            this.menuOpen = false;
            this.contextAction(menuId);
        },
        categoriesByParent(level) {
            let parent = level == 0 ? null : this.categoryPath[level-1].id
            return this.data.categories.filter(item => item.parent == parent)
        },
        terminalNodeFromPath(path) {
          return path.reduce((acc, curr) => curr.id == 0 ? acc : curr.id, null);
        },
        pathFromTerminalNode(category) {
            let result = [];
            let node = category;
            while(true) {
                result.push( { id: node } );
                node = this.data.categories.find(item => item.id == node).parent;
                if (node == undefined) break;
            }
            return result
        },
        resetCategory() {
            if (this.categoryPath.length > 0) { this.categoryPath[0].id = 0; };
        },
        loadTransactions() {
            this.loading = true
            this.transactions = []
            fetch("/transactions?account_id=" + this.account, {
                headers: {
                    'Content-Type': 'application/json'
                },
                method: 'GET'
            }).then(response => {
                this.loading = false;
                this.resultCode = response.status;
                if (!response.ok) {
                    throw Error(response.statusText);
                }
                response.json().then(data => { this.transactions = data } );
            }).catch((error) => { this.errorHandler(error); });
        },
        menu : [
            {
                id: 'edit',
                iconPath: iconPaths.edit,
                label: messages.menu_edit,
                requiresEdit: true
            },
            {
                id: 'clone',
                iconPath: iconPaths.content_copy,
                label: messages.menu_clone_transaction,
                requiresEdit: true
            },
            {
                id: 'delete',
                iconPath: iconPaths.delete,
                label: messages.menu_delete,
                requiresEdit: false
            }
        ],
        contextAction(menuId) {
            switch(menuId) {
                case "edit": {
                    this.loadTransaction(this.activeTransaction);
                    this.id = this.activeTransaction.id;
                    break;
                }
                case "clone": {
                    this.loadTransaction(this.activeTransaction);
                    this.id = 0;
                    break;
                }
                case "delete": {
                    if (confirm(messages.warning_delete_transaction)) {
                        fetch("/transactions/" + this.activeTransaction.id, {
                            method: 'DELETE'
                        }).then(response => {
                            this.resultCode = response.status;
                            if (!response.ok) {
                                    throw Error(response.statusText);
                            }
                            response.text().then(text => {
                                this.resultText = text
                            });
                            this.loadTransactions();
                        }).catch((error) => { this.errorHandler(error); });
                    }
                    break;
                }
            }
            this.activeTransaction = null
        },
        errorHandler(error) {
             console.error(error);
             this.resultText = error.message
        },
        isEditable(transaction) {
            if (!transaction) {
                return false;
            }
            return transaction.category != 0 && transaction.transferPeer == undefined
        },
        init() {
            this.account = this.data.accounts[0].id;
            this.$watch('account', _ => {
                this.loadTransactions();
                if (this.id > 0) alert(message("webui_warning_move_transaction", {account: this.accountLabel}));
            });
            this.$watch('amount', value => { if (value < 0) this.amount = -value } );
            ${categoryWatchers}
            this.loadTransactions();
        }
    }))
})

function formatPart(number) {
    return number.toString().padStart(2, '0')
}

function formatDate(date) {
  let month = formatPart(date.getMonth() + 1);
  let day = formatPart(date.getDate());
  let year = date.getFullYear();
  return [year, month, day].join('-');
}

function formatTime(date) {
  let hours = formatPart(date.getHours());
  let minutes = formatPart(date.getMinutes());
  return [hours, minutes].join(':');
}

function positionPopup(event, menu) {
    menu.style.top = event.pageY + "px"
    menu.style.left = event.pageX + "px"
}

function message(message, data) {
  const pattern = /{\s*(\w+?)\s*}/g;
  return messages[message].replace(pattern, (_, token) => data[token] || '');
}
