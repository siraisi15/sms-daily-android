package org.fossify.messages.activities

import android.app.Activity
import android.icu.text.AlphabeticIndex
import android.content.Intent
import android.os.Bundle
import android.provider.ContactsContract.Contacts
import org.fossify.commons.helpers.ensureBackgroundThread
import android.view.WindowManager
import android.widget.Toast
import com.reddit.indicatorfastscroll.FastScrollItemIndicator
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.areSystemAnimationsEnabled
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.getColorStateList
import org.fossify.commons.extensions.getContrastColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.hasPermission
import org.fossify.commons.extensions.hideKeyboard
import org.fossify.commons.extensions.maybeShowNumberPickerDialog
import org.fossify.commons.extensions.normalizeString
import org.fossify.commons.extensions.onTextChangeListener
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.underlineText
import org.fossify.commons.extensions.updateTextColors
import org.fossify.commons.extensions.value
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.PERMISSION_READ_CONTACTS
import org.fossify.commons.helpers.SimpleContactsHelper
import org.fossify.commons.models.SimpleContact
import org.fossify.messages.R
import org.fossify.messages.adapters.ContactsAdapter
import org.fossify.messages.databinding.ActivityNewConversationBinding
import org.fossify.messages.extensions.getThreadId
import org.fossify.messages.helpers.SmsIntentParser
import org.fossify.messages.helpers.THREAD_ID
import org.fossify.messages.helpers.THREAD_NUMBER
import org.fossify.messages.helpers.THREAD_TEXT
import org.fossify.messages.helpers.THREAD_TITLE
import org.fossify.messages.messaging.isShortCodeWithLetters
import java.net.URLDecoder
import java.util.Locale

class NewConversationActivity : SimpleActivity() {
    private var allContacts = ArrayList<SimpleContact>()
    private var isPickMode = false
    private val initials by lazy {
        AlphabeticIndex<Unit>(Locale.CHINA).addLabels(Locale.ENGLISH)
            .setUnderflowLabel("#").setInflowLabel("#").setOverflowLabel("#")
            .buildImmutableIndex()
    }

    private fun initial(name: String): String {
        val key = name.trim()
        return if (key.isEmpty()) "#" else initials.getBucket(initials.getBucketIndex(key)).label
    }
    private var sharedText = ""

    private val binding by viewBinding(ActivityNewConversationBinding::inflate)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val requestedPickMode = intent.getBooleanExtra(EXTRA_PICK_MODE, false)
        if (requestedPickMode && !isInternalCaller()) {
            // This picker is an in-app helper only. Never return contact data to another app.
            setResult(Activity.RESULT_CANCELED)
            finish()
            return
        }
        isPickMode = requestedPickMode
        setContentView(binding.root)
        updateTextColors(binding.newConversationHolder)

        setupEdgeToEdge(padBottomImeAndSystem = listOf(binding.contactsList))
        setupMaterialScrollListener(
            scrollingView = binding.contactsList,
            topAppBar = binding.newConversationAppbar
        )

        if (isPickMode) {
            setupPickMode()
        } else {
            if (isThirdPartyIntent()) {
                return
            }
            setupNewConversationMode()
        }
    }

    override fun onResume() {
        super.onResume()
        setupTopAppBar(binding.newConversationAppbar, NavigationIcon.Arrow)
        binding.newConversationToolbar.title = title
        binding.noContactsPlaceholder2.setTextColor(getProperPrimaryColor())
        binding.noContactsPlaceholder2.underlineText()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_CONTACT_REQUEST && resultCode == Activity.RESULT_OK) {
            val number = data?.getStringExtra(EXTRA_SELECTED_NUMBER).orEmpty()
            if (number.isNotEmpty()) {
                binding.newConversationAddress.setText(number)
                binding.newConversationAddress.setSelection(binding.newConversationAddress.length())
                binding.newConversationConfirm.beVisibleIf(number.length > 2)
            }
        }
    }

    private fun isInternalCaller(): Boolean {
        return callingActivity?.packageName == packageName
    }

    private fun setupNewConversationMode() {
        title = getString(R.string.new_conversation)
        binding.newConversationAddress.setRawInputType(android.text.InputType.TYPE_CLASS_PHONE)
        binding.newConversationAddress.hint = getString(R.string.sms_recipient_number)

        binding.contactsList.beGone()
        binding.contactsLetterFastscroller.beGone()
        binding.contactsLetterFastscrollerThumb.beGone()
        binding.noContactsPlaceholder.beGone()
        binding.noContactsPlaceholder2.beGone()

        binding.newConversationConfirm.applyColorFilter(getProperTextColor())
        binding.newConversationPickContact.applyColorFilter(getProperTextColor())
        binding.newConversationPickContact.setOnClickListener {
            launchContactPicker()
        }

        binding.newConversationAddress.onTextChangeListener { text ->
            binding.newConversationConfirm.beVisibleIf(text.length > 2)
        }

        binding.newConversationConfirm.setOnClickListener {
            val number = binding.newConversationAddress.value.trim()
            if (number.isEmpty()) {
                return@setOnClickListener
            }
            if (isGroupRecipient(number)) {
                toast(R.string.sms_group_send_not_supported)
                return@setOnClickListener
            }
            if (isShortCodeWithLetters(number)) {
                binding.newConversationAddress.setText("")
                toast(R.string.invalid_short_code, length = Toast.LENGTH_LONG)
                return@setOnClickListener
            }
            launchThreadActivity(number, number, sharedText)
        }

        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        binding.newConversationAddress.requestFocus()
    }

    private fun setupPickMode() {
        title = getString(R.string.sms_pick_contact)
        binding.newConversationAddress.hint = getString(R.string.sms_search_contacts)
        binding.newConversationConfirm.beGone()
        binding.newConversationPickContact.beGone()

        binding.contactsList.beGone()
        binding.contactsLetterFastscroller.beGone()
        binding.contactsLetterFastscrollerThumb.beGone()
        binding.noContactsPlaceholder.beGone()
        binding.noContactsPlaceholder2.beGone()

        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        // READ_CONTACTS is optional for the app, but required to show contacts for selection.
        handlePermission(PERMISSION_READ_CONTACTS) {
            initPickMode()
        }
    }

    private fun initPickMode() {
        binding.newConversationAddress.onTextChangeListener { searchString ->
            filterContacts(searchString)
        }

        binding.noContactsPlaceholder2.setOnClickListener {
            handlePermission(PERMISSION_READ_CONTACTS) {
                if (it) {
                    fetchContacts()
                }
            }
        }

        val properPrimaryColor = getProperPrimaryColor()
        binding.contactsLetterFastscroller.textColor = getProperTextColor().getColorStateList()
        binding.contactsLetterFastscroller.pressedTextColor = properPrimaryColor
        binding.contactsLetterFastscrollerThumb.setupWithFastScroller(binding.contactsLetterFastscroller)
        binding.contactsLetterFastscrollerThumb.textColor = properPrimaryColor.getContrastColor()
        binding.contactsLetterFastscrollerThumb.thumbColor = properPrimaryColor.getColorStateList()

        fetchContacts()
    }

    private fun isThirdPartyIntent(): Boolean {
        if (hasNonTextShare()) {
            toast(R.string.sms_non_text_send_not_supported)
            finish()
            return true
        }
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            sharedText = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            return false
        }

        val result = SmsIntentParser.parse(intent) ?: return false
        val (body, recipients) = result
        if (recipients.isEmpty()) {
            sharedText = body
            return false
        }
        val rawRecipient = recipients.replace("+", "%2b").trim()
        val decodedRecipient = try {
            URLDecoder.decode(rawRecipient, "UTF-8")
        } catch (_: IllegalArgumentException) {
            toast(R.string.sms_invalid_recipient)
            finish()
            return true
        } catch (_: Exception) {
            toast(R.string.sms_invalid_recipient)
            finish()
            return true
        }
        if (decodedRecipient.isEmpty()) {
            return false
        }
        if (isGroupRecipient(decodedRecipient)) {
            toast(R.string.sms_group_send_not_supported)
            finish()
            return true
        }
        launchThreadActivity(decodedRecipient, "", body)
        finish()
        return true
    }

    private fun hasNonTextShare(): Boolean {
        if (intent.hasExtra(Intent.EXTRA_STREAM)) {
            return true
        }
        val clipData = intent.clipData
        if (clipData != null) {
            for (index in 0 until clipData.itemCount) {
                if (clipData.getItemAt(index).uri != null) {
                    return true
                }
            }
        }
        val mimeType = intent.type
        return !mimeType.isNullOrBlank() && !mimeType.startsWith("text/")
    }

    private fun fetchContacts() {
        SimpleContactsHelper(this).getAvailableContacts(false) { contacts ->
            ensureBackgroundThread {
                val names = readDisplayNames()
                contacts.forEach { contact ->
                    names[contact.contactId]?.let { contact.name = it }
                }
                runOnUiThread {
                    if (!isDestroyed && !isFinishing) {
                        allContacts = contacts
                        filterContacts(binding.newConversationAddress.value)
                    }
                }
            }
        }
    }

    // Read the same aggregate display label as Contacts. Never parse or reorder its parts.
    private fun readDisplayNames(): Map<Int, String> {
        val names = mutableMapOf<Int, String>()
        val fields = arrayOf(Contacts._ID, Contacts.DISPLAY_NAME_PRIMARY)
        try {
            contentResolver.query(Contacts.CONTENT_URI, fields, null, null, null)?.use { rows ->
                while (rows.moveToNext()) {
                    val label = rows.getString(1)
                    if (!label.isNullOrBlank()) names[rows.getInt(0)] = label
                }
            }
        } catch (_: SecurityException) {
            return emptyMap()
        }
        return names
    }

    private fun filterContacts(searchString: String) {
        val filteredContacts = ArrayList<SimpleContact>()
        allContacts.forEach { contact ->
            if (contact.phoneNumbers.any { it.normalizedNumber.contains(searchString, true) } ||
                contact.name.contains(searchString, true) ||
                contact.name.contains(searchString.normalizeString(), true) ||
                contact.name.normalizeString().contains(searchString, true)) {
                filteredContacts.add(contact)
            }
        }

        val collator = java.text.Collator.getInstance(Locale.CHINA)
        filteredContacts.sortWith(compareBy<SimpleContact> { initial(it.name) }
            .thenComparator { a, b -> collator.compare(a.name, b.name) })
        setupAdapter(filteredContacts)
    }

    private fun setupAdapter(contacts: ArrayList<SimpleContact>) {
        val hasContacts = contacts.isNotEmpty()
        binding.contactsList.beVisibleIf(hasContacts)
        binding.noContactsPlaceholder.beVisibleIf(!hasContacts)
        binding.noContactsPlaceholder2.beVisibleIf(
            !hasContacts && !hasPermission(PERMISSION_READ_CONTACTS)
        )
        binding.contactsLetterFastscroller.beVisibleIf(hasContacts)
        binding.contactsLetterFastscrollerThumb.beVisibleIf(hasContacts)

        if (!hasContacts) {
            val placeholderText = if (hasPermission(PERMISSION_READ_CONTACTS)) {
                org.fossify.commons.R.string.no_contacts_found
            } else {
                org.fossify.commons.R.string.no_access_to_contacts
            }
            binding.noContactsPlaceholder.text = getString(placeholderText)
        }

        val currAdapter = binding.contactsList.adapter
        if (currAdapter == null) {
            ContactsAdapter(this, contacts, binding.contactsList) { item ->
                selectContact(item as SimpleContact)
            }.apply {
                binding.contactsList.adapter = this
            }

            if (areSystemAnimationsEnabled) {
                binding.contactsList.scheduleLayoutAnimation()
            }
        } else {
            (currAdapter as ContactsAdapter).updateContacts(contacts)
        }

        setupLetterFastscroller(contacts)
    }

    private fun selectContact(contact: SimpleContact) {
        if (!isPickMode || !isInternalCaller()) {
            return
        }
        val numbers = contact.phoneNumbers
        if (numbers.isEmpty()) {
            return
        }
        if (numbers.size == 1) {
            val number = numbers.first()
            returnSelectedNumber(number.normalizedNumber.ifBlank { number.value })
            return
        }
        maybeShowNumberPickerDialog(numbers) { number ->
            returnSelectedNumber(number.normalizedNumber.ifBlank { number.value })
        }
    }

    private fun returnSelectedNumber(number: String) {
        if (!isPickMode || !isInternalCaller()) {
            return
        }
        val selectedNumber = number.trim()
        if (selectedNumber.isEmpty()) {
            return
        }
        hideKeyboard()
        setResult(Activity.RESULT_OK, Intent().apply {
            putExtra(EXTRA_SELECTED_NUMBER, selectedNumber)
        })
        finish()
    }

    private fun launchContactPicker() {
        hideKeyboard()
        startActivityForResult(
            Intent(this, NewConversationActivity::class.java).apply {
                putExtra(EXTRA_PICK_MODE, true)
            },
            PICK_CONTACT_REQUEST
        )
    }

    private fun setupLetterFastscroller(contacts: ArrayList<SimpleContact>) {
        binding.contactsLetterFastscroller.setupWithRecyclerView(binding.contactsList, { position ->
            FastScrollItemIndicator.Text(contacts.getOrNull(position)?.let { initial(it.name) }.orEmpty())
        })
    }

    private fun launchThreadActivity(phoneNumber: String, name: String, body: String = "") {
        val number = phoneNumber.trim()
        if (number.isEmpty()) {
            return
        }
        if (isGroupRecipient(number)) {
            toast(R.string.sms_group_send_not_supported)
            return
        }
        hideKeyboard()
        val messageBody = body
            .ifEmpty { sharedText }
            .ifEmpty { intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty() }
        Intent(this, ThreadActivity::class.java).apply {
            putExtra(THREAD_ID, getThreadId(number))
            putExtra(THREAD_TITLE, name)
            putExtra(THREAD_TEXT, messageBody)
            putExtra(THREAD_NUMBER, number)
            startActivity(this)
        }
    }

    private fun isGroupRecipient(value: String): Boolean {
        val trimmed = value.trim()
        return trimmed.startsWith("[") || trimmed.any { it in ";,，；\r\n" }
    }

    companion object {
        private const val EXTRA_PICK_MODE = "pick_contact_mode"
        private const val EXTRA_SELECTED_NUMBER = "selected_number"
        private const val PICK_CONTACT_REQUEST = 1001
    }
}
