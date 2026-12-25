package com.dhakirati.app.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.dhakirati.app.DhakiratiApp
import com.dhakirati.app.R
import com.dhakirati.app.data.db.MemoryEntity
import com.dhakirati.app.databinding.ActivityOnboardingBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class OnboardingActivity : AppCompatActivity() {

    private lateinit var binding: ActivityOnboardingBinding
    private var currentStep = 0
    private val totalSteps = 3

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityOnboardingBinding.inflate(layoutInflater)
        setContentView(binding.root)

        updateStepUi()

        binding.btnSkip.setOnClickListener {
            finishOnboarding(saveInputs = false)
        }

        binding.btnPrev.setOnClickListener {
            if (currentStep > 0) {
                currentStep--
                binding.viewFlipper.displayedChild = currentStep
                updateStepUi()
            }
        }

        binding.btnNext.setOnClickListener {
            if (currentStep < totalSteps - 1) {
                currentStep++
                binding.viewFlipper.displayedChild = currentStep
                updateStepUi()
            } else {
                finishOnboarding(saveInputs = true)
            }
        }
    }

    private fun updateStepUi() {
        binding.onbProgress.progress = currentStep + 1
        binding.btnPrev.visibility = if (currentStep == 0) View.INVISIBLE else View.VISIBLE
        binding.btnNext.text = getString(
            if (currentStep == totalSteps - 1) R.string.onb_finish else R.string.onb_next
        )
    }

    private fun finishOnboarding(saveInputs: Boolean) {
        val app = application as DhakiratiApp
        val instructions = binding.etOnbInstructions.text?.toString()?.trim().orEmpty()
        val memoryText = binding.etOnbMemory.text?.toString()?.trim().orEmpty()
        val memoryTags = binding.etOnbMemoryTags.text?.toString()?.trim().orEmpty()

        binding.btnNext.isEnabled = false
        binding.btnSkip.isEnabled = false

        lifecycleScope.launch {
            withContext(Dispatchers.IO) {
                if (saveInputs) {
                    if (instructions.isNotEmpty()) {
                        app.settingsStore.setInstructions(instructions)
                    }
                    if (memoryText.isNotEmpty()) {
                        app.database.memoryDao().insert(
                            MemoryEntity(
                                text = memoryText,
                                tags = memoryTags,
                                enabled = true
                            )
                        )
                    }
                }
                app.settingsStore.setOnboardingDone(true)
            }

            val intent = Intent(this@OnboardingActivity, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            startActivity(intent)
            finish()
        }
    }
}
