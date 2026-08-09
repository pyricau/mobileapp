package org.modelcontextprotocol.android.sample

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView

/**
 * The sample's only screen: the notes an agent can see, and which agents may see them.
 *
 * Views are built in code rather than in XML to keep the sample's surface area on the MCP
 * integration. The interesting part is the agents section — it is the consent UI that
 * [NotesMcpProvider.isCallerAllowed] consults, and the reason authorization lives in the app that
 * owns the data rather than in a manifest permission.
 */
class MainActivity : Activity() {

    private lateinit var notes: NotesStore
    private lateinit var access: AgentAccessStore
    private lateinit var notesSection: LinearLayout
    private lateinit var agentsSection: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        notes = NotesStore(this)
        access = AgentAccessStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
        }

        root.addView(header("Notes"))
        notesSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(notesSection)
        root.addView(addNoteRow())

        root.addView(header("Agents"))
        root.addView(
            body(
                "Apps that may use this app's MCP tools. An agent that calls before you allow it " +
                    "is rejected and listed here.",
            ),
        )
        agentsSection = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(agentsSection)

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        // Refreshed here rather than observed, because the writer is another process: an agent's
        // tool call lands in NotesMcpProvider, not in this activity.
        renderNotes()
        renderAgents()
    }

    private fun renderNotes() {
        notesSection.removeAllViews()
        val all = notes.list()
        if (all.isEmpty()) {
            notesSection.addView(body("No notes yet. Add one below, or ask an agent to."))
            return
        }
        all.forEach { note ->
            notesSection.addView(
                LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        TextView(this@MainActivity).apply {
                            text = note.text
                            ellipsize = TextUtils.TruncateAt.END
                            maxLines = 2
                            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
                        },
                    )
                    addView(
                        Button(this@MainActivity).apply {
                            text = "Delete"
                            setOnClickListener {
                                notes.remove(note.id)
                                renderNotes()
                            }
                        },
                    )
                },
            )
        }
    }

    private fun renderAgents() {
        agentsSection.removeAllViews()
        val allowed = access.allowed()
        val pending = access.pending()
        if (allowed.isEmpty() && pending.isEmpty()) {
            agentsSection.addView(body("No agent has asked for access yet."))
            return
        }
        (allowed.sorted() + pending.sorted()).forEach { packageName ->
            agentsSection.addView(
                Switch(this).apply {
                    text = packageName
                    isChecked = packageName in allowed
                    layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
                    setOnCheckedChangeListener { _, checked ->
                        access.setAllowed(packageName, checked)
                    }
                },
            )
        }
    }

    private fun addNoteRow(): View {
        val input = EditText(this).apply {
            hint = "New note"
            layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(input)
            addView(
                Button(this@MainActivity).apply {
                    text = "Add"
                    setOnClickListener {
                        val text = input.text.toString()
                        if (text.isNotBlank()) {
                            notes.add(text)
                            input.setText("")
                            renderNotes()
                        }
                    }
                },
            )
        }
    }

    private fun header(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
        setTextColor(Color.BLACK)
        setPadding(0, dp(20), 0, dp(8))
    }

    private fun body(text: String) = TextView(this).apply {
        this.text = text
        setPadding(0, 0, 0, dp(8))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
