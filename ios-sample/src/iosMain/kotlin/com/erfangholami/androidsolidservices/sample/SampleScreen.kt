package com.erfangholami.androidsolidservices.sample

import com.erfangholami.androidsolidservices.shared.result.SolidResultException
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import platform.Foundation.NSUserDefaults
import platform.UIKit.NSLayoutConstraint
import platform.UIKit.UIAction
import platform.UIKit.UIButton
import platform.UIKit.UIButtonTypeSystem
import platform.UIKit.UIColor
import platform.UIKit.UIControlEventTouchUpInside
import platform.UIKit.UIControlStateNormal
import platform.UIKit.UIFont
import platform.UIKit.UIKeyboardTypeURL
import platform.UIKit.UILayoutConstraintAxisVertical
import platform.UIKit.UIStackView
import platform.UIKit.UITextAutocapitalizationType
import platform.UIKit.UITextAutocorrectionType
import platform.UIKit.UITextBorderStyle
import platform.UIKit.UITextField
import platform.UIKit.UITextView
import platform.UIKit.UIViewController
import platform.UIKit.systemBackgroundColor

/** Returns the screen of the sample, for the app in Swift. */
public fun sampleScreen(): UIViewController = SampleScreen()

private const val MARGIN = 16.0

private class SampleScreen : UIViewController(nibName = null, bundle = null) {

    private val scope = MainScope()
    private val pod = SamplePod()

    private val provider = UITextField().apply {
        borderStyle = UITextBorderStyle.UITextBorderStyleRoundedRect
        keyboardType = UIKeyboardTypeURL
        autocapitalizationType = UITextAutocapitalizationType.UITextAutocapitalizationTypeNone
        autocorrectionType = UITextAutocorrectionType.UITextAutocorrectionTypeNo
        text = NSUserDefaults.standardUserDefaults.stringForKey("provider") ?: "https://solidcommunity.net"
    }

    private val output = UITextView().apply {
        setEditable(false)
        font = UIFont.systemFontOfSize(14.0)
    }

    @OptIn(ExperimentalForeignApi::class)
    override fun viewDidLoad() {
        super.viewDidLoad()
        view.backgroundColor = UIColor.systemBackgroundColor
        val content = UIStackView(
            arrangedSubviews = listOf(
                provider,
                button("Sign in") { signIn() },
                button("Write a file") { write() },
                button("Sign out") { signOut() },
                output,
            ),
        ).apply {
            axis = UILayoutConstraintAxisVertical
            spacing = MARGIN
            translatesAutoresizingMaskIntoConstraints = false
        }
        view.addSubview(content)
        val area = view.safeAreaLayoutGuide
        NSLayoutConstraint.activateConstraints(
            listOf(
                content.topAnchor.constraintEqualToAnchor(area.topAnchor, constant = MARGIN),
                content.bottomAnchor.constraintEqualToAnchor(area.bottomAnchor, constant = -MARGIN),
                content.leadingAnchor.constraintEqualToAnchor(area.leadingAnchor, constant = MARGIN),
                content.trailingAnchor.constraintEqualToAnchor(area.trailingAnchor, constant = -MARGIN),
            ),
        )
        start { show() }
    }

    private suspend fun signIn() {
        pod.signIn(provider.text.orEmpty())
        show()
    }

    private suspend fun write() {
        pod.user()?.let { pod.write(it, "This file is from the iOS sample.") }
        show()
    }

    private suspend fun signOut() {
        pod.user()?.let { pod.signOut(it) }
        show()
    }

    private suspend fun show() {
        val user = pod.user()
        output.text = if (user == null) "Nobody is signed in." else (listOf(user, "") + pod.content(user)).joinToString("\n")
    }

    private fun button(title: String, step: suspend () -> Unit): UIButton = UIButton.buttonWithType(UIButtonTypeSystem).apply {
        setTitle(title, forState = UIControlStateNormal)
        val action = UIAction.actionWithTitle(title, image = null, identifier = null) { start(step) }
        addAction(action, forControlEvents = UIControlEventTouchUpInside)
    }

    private fun start(step: suspend () -> Unit) {
        output.text = "…"
        scope.launch {
            try {
                step()
            } catch (e: SolidResultException) {
                output.text = e.error.message
            }
        }
    }
}
