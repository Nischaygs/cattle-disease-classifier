package com.example.cattlediseaseclassifier

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// --- CONFIGURATION ---
const val GEMINI_API_KEY = "YOUR_ACTUAL_API_KEY"

enum class Screen {
    UserLogin, AdminLogin, Main, AdminPanel
}

data class AnalysisInfo(
    val disease: String = "",
    val confidence: Float = 0f,
    val bodyPart: String = "N/A",
    val specialist: String = "Cattle Disease Classifier",
    val actions: List<String> = emptyList(),
    val treatment: List<String> = emptyList(),
    val urgent: List<String> = emptyList(),
    val medicines: List<String> = emptyList()
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Color(0xFF3949AB))) {
                var currentScreen by remember { mutableStateOf(Screen.UserLogin) }

                Surface(modifier = Modifier.fillMaxSize()) {
                    AnimatedContent(
                        targetState = currentScreen,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "ScreenTransition"
                    ) { screen ->
                        when (screen) {
                            Screen.UserLogin -> LoginScreen(
                                isAdmin = false,
                                onLoginSuccess = { currentScreen = Screen.Main },
                                onSwitchMode = { currentScreen = Screen.AdminLogin }
                            )
                            Screen.AdminLogin -> LoginScreen(
                                isAdmin = true,
                                onLoginSuccess = { currentScreen = Screen.AdminPanel },
                                onSwitchMode = { currentScreen = Screen.UserLogin }
                            )
                            Screen.Main -> CattleHealthScreen(onLogout = { currentScreen = Screen.UserLogin })
                            Screen.AdminPanel -> AdminPanelScreen(onLogout = { currentScreen = Screen.UserLogin })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DashboardBackground(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF7986CB), Color(0xFF3F51B5), Color(0xFF283593))
                )
            )
    ) {
        content()
    }
}

@Composable
fun LoginScreen(isAdmin: Boolean, onLoginSuccess: () -> Unit, onSwitchMode: () -> Unit) {
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }

    DashboardBackground {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.95f)),
                elevation = CardDefaults.cardElevation(12.dp)
            ) {
                Column(modifier = Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = if (isAdmin) Icons.Default.AdminPanelSettings else Icons.Default.Agriculture,
                        contentDescription = null, modifier = Modifier.size(72.dp), tint = Color(0xFF3949AB)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(text = if (isAdmin) "Admin Access" else "Farmer Login", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(32.dp))
                    OutlinedTextField(
                        value = email, onValueChange = { email = it }, label = { Text("Email") },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = password, onValueChange = { password = it }, label = { Text("Password") },
                        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff, null)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(
                        onClick = onLoginSuccess, modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(16.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3949AB))
                    ) {
                        Text("LOGIN", fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = onSwitchMode) {
                        Text(if (isAdmin) "Farmer Login" else "Administrator Login", color = Color(0xFF3949AB))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CattleHealthScreen(onLogout: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var imageUri by remember { mutableStateOf<Uri?>(null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var resultInfo by remember { mutableStateOf<AnalysisInfo?>(null) }
    var isLoading by remember { mutableStateOf(false) }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        imageUri = uri
        uri?.let {
            bitmap = if (Build.VERSION.SDK_INT < 28) MediaStore.Images.Media.getBitmap(context.contentResolver, it)
            else ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, it))
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Agriculture, null, tint = Color.White)
                        Spacer(Modifier.width(12.dp))
                        Text("Cattle Disease Detection", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    }
                },
                actions = { IconButton(onClick = onLogout) { Icon(Icons.AutoMirrored.Filled.Logout, null, tint = Color.White) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF2C3E50))
            )
        }
    ) { padding ->
        DashboardBackground {
            LazyColumn(modifier = Modifier.padding(padding).fillMaxSize().padding(16.dp)) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        // Upload Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.PhotoCamera, null, modifier = Modifier.size(24.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Text("Upload Cattle Image", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                                }
                                Text("Upload an image for AI-powered disease detection", fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(vertical = 4.dp))
                                Spacer(Modifier.height(16.dp))
                                Box(
                                    modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(12.dp))
                                        .background(Color(0xFFF5F5F5)).clickable { launcher.launch("image/*") },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (imageUri != null) {
                                        AsyncImage(model = imageUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                    } else {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Icon(Icons.Default.CloudUpload, null, modifier = Modifier.size(48.dp), tint = Color.LightGray)
                                            Text("Tap to select image", color = Color.LightGray, fontSize = 12.sp)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(20.dp))
                                Button(
                                    onClick = {
                                        if (bitmap != null) {
                                            isLoading = true
                                            scope.launch {
                                                if (GEMINI_API_KEY == "YOUR_ACTUAL_API_KEY") {
                                                    delay(2000)
                                                    resultInfo = AnalysisInfo(
                                                        disease = "Lumpy Skin Disease",
                                                        confidence = 0.9263f,
                                                        bodyPart = "GENERAL_BODY",
                                                        actions = listOf("Isolate the affected animal IMMEDIATELY", "Measure body temperature (normal: 38-39°C)", "Provide clean, cool drinking water"),
                                                        treatment = listOf("Apply antiseptic solution on nodules", "Give paracetamol for fever", "Provide soft, easy-to-eat feed"),
                                                        urgent = listOf("Body temperature above 40°C", "Difficulty breathing", "Refusal to eat or drink for > 12h"),
                                                        medicines = listOf("Streptopenicillin (Antibiotic)", "Meloxicam (Anti-inflammatory)")
                                                    )
                                                } else {
                                                    try {
                                                        val model = GenerativeModel("gemini-1.5-flash", GEMINI_API_KEY)
                                                        val response = model.generateContent(content {
                                                            image(bitmap!!)
                                                            text("Analyze cattle disease. Respond ONLY in this JSON-like format: DISEASE: [name], CONFIDENCE: [0.xx], BODY PART: [part], ACTIONS: [item1;item2], TREATMENT: [item1;item2], URGENT: [item1;item2], MEDICINES: [item1;item2]")
                                                        })
                                                        resultInfo = parseResponse(response.text ?: "")
                                                    } catch (e: Exception) {
                                                        resultInfo = AnalysisInfo(disease = "Error: ${e.message}")
                                                    }
                                                }
                                                isLoading = false
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(50.dp),
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF27AE60)),
                                    enabled = !isLoading && bitmap != null
                                ) {
                                    if (isLoading) CircularProgressIndicator(modifier = Modifier.size(24.dp), color = Color.White)
                                    else {
                                        Icon(Icons.Default.Analytics, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Analyze Image", fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // Instructions Card
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = Color.White)
                        ) {
                            Column(Modifier.padding(20.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Info, null, modifier = Modifier.size(24.dp), tint = Color(0xFF3949AB))
                                    Spacer(Modifier.width(12.dp))
                                    Text("Instructions", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                                }
                                Spacer(Modifier.height(12.dp))
                                val instructions = listOf(
                                    "Upload a clear image of cattle",
                                    "Supported areas: Body, Foot, Udder, Tongue",
                                    "AI will detect body part automatically",
                                    "Get instant diagnosis and recommendations",
                                    "Download detailed medical report"
                                )
                                instructions.forEach { text ->
                                    Row(verticalAlignment = Alignment.Top, modifier = Modifier.padding(vertical = 4.dp)) {
                                        Icon(Icons.Default.CheckCircle, null, modifier = Modifier.size(18.dp), tint = Color(0xFF27AE60))
                                        Spacer(Modifier.width(8.dp))
                                        Text(text, fontSize = 13.sp)
                                    }
                                }
                                Spacer(Modifier.height(16.dp))
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF9C4)), shape = RoundedCornerShape(8.dp)) {
                                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.Warning, null, tint = Color(0xFFFBC02D), modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Note: This is a diagnostic aid tool. Always consult a veterinarian for confirmation.", fontSize = 11.sp, color = Color(0xFF5D4037))
                                    }
                                }
                            }
                        }
                    }
                }

                if (resultInfo != null) {
                    item {
                        Spacer(Modifier.height(24.dp))
                        ResultPanel(resultInfo!!)
                    }
                }
            }
        }
    }
}

@Composable
fun ResultPanel(info: AnalysisInfo) {
    Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        // Main Diagnosis Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)),
            elevation = CardDefaults.cardElevation(4.dp)
        ) {
            Column(Modifier.padding(24.dp).fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.NotificationsActive, null, tint = Color.Red, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(12.dp))
                Text(info.disease, fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, color = Color(0xFFB71C1C))
                Spacer(Modifier.height(12.dp))
                Surface(color = Color(0xFF1E88E5), shape = RoundedCornerShape(24.dp)) {
                    Text("Confidence: ${(info.confidence * 100).toInt()}%", color = Color.White, modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
                Text("Body Part Detected: ${info.bodyPart}", fontSize = 12.sp, color = Color.Gray, fontWeight = FontWeight.Bold)
                Text("Specialist Used: ${info.specialist}", fontSize = 12.sp, color = Color.Gray)
            }
        }

        // Detection Result (Confidence Bar)
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.BarChart, null, tint = Color(0xFF3949AB))
                    Spacer(Modifier.width(8.dp))
                    Text("Detection Result", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
                Spacer(Modifier.height(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(info.disease, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.width(120.dp))
                    LinearProgressIndicator(progress = info.confidence, modifier = Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)), color = Color(0xFF3498DB), trackColor = Color(0xFFE0E0E0))
                    Spacer(Modifier.width(12.dp))
                    Text("${(info.confidence * 100).toInt()}%", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }

        // Medical Recommendations Sections
        Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.HealthAndSafety, null, tint = Color(0xFF2C3E50), modifier = Modifier.size(24.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("Medical Recommendations", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                }
                Spacer(Modifier.height(20.dp))
                RecommendationItem("IMMEDIATE ACTIONS", info.actions, Color(0xFFE74C3C), Icons.Default.Security)
                RecommendationItem("FIRST AID TREATMENT", info.treatment, Color(0xFF3498DB), Icons.Default.MedicalServices)
                RecommendationItem("CALL VET URGENTLY IF:", info.urgent, Color(0xFFF1C40F), Icons.Default.PhoneInTalk)
                RecommendationItem("RECOMMENDED MEDICINES", info.medicines, Color(0xFF27AE60), Icons.Default.Medication)
            }
        }
        Spacer(Modifier.height(20.dp))
    }
}

@Composable
fun RecommendationItem(title: String, items: List<String>, color: Color, icon: ImageVector) {
    Column(Modifier.padding(vertical = 10.dp)) {
        Surface(color = color, modifier = Modifier.fillMaxWidth().height(36.dp), shape = RoundedCornerShape(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(10.dp))
        if (items.isEmpty()) {
            Text("No specific recommendations provided.", fontSize = 13.sp, modifier = Modifier.padding(horizontal = 8.dp), color = Color.Gray)
        } else {
            items.forEach { item ->
                Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.Top) {
                    Icon(Icons.Default.Check, null, modifier = Modifier.size(14.dp), tint = color)
                    Spacer(Modifier.width(8.dp))
                    Text(item, fontSize = 13.sp, lineHeight = 18.sp)
                }
            }
        }
    }
}

fun parseResponse(text: String): AnalysisInfo {
    return try {
        AnalysisInfo(
            disease = text.substringAfter("DISEASE:").substringBefore(",").trim(),
            confidence = text.substringAfter("CONFIDENCE:").substringBefore(",").trim().replace("[","").replace("]","").toFloatOrNull() ?: 0.9f,
            bodyPart = text.substringAfter("BODY PART:").substringBefore(",").trim(),
            actions = text.substringAfter("ACTIONS:").substringBefore(",").trim().split(";").map { it.trim().removeSurrounding("[", "]") },
            treatment = text.substringAfter("TREATMENT:").substringBefore(",").trim().split(";").map { it.trim().removeSurrounding("[", "]") },
            urgent = text.substringAfter("URGENT:").substringBefore(",").trim().split(";").map { it.trim().removeSurrounding("[", "]") },
            medicines = text.substringAfter("MEDICINES:").trim().split(";").map { it.trim().removeSurrounding("[", "]") }
        )
    } catch (e: Exception) {
        AnalysisInfo(disease = "Analysis Complete", actions = listOf(text))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminPanelScreen(onLogout: () -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("Admin Dashboard") }, actions = { IconButton(onClick = onLogout) { Icon(Icons.AutoMirrored.Filled.Logout, null) } }) }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().padding(24.dp)) {
            Text("Statistics", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(24.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                StatCard("Users", "128", Icons.Default.People, Modifier.weight(1f))
                StatCard("Scans", "1,024", Icons.Default.QrCodeScanner, Modifier.weight(1f))
            }
        }
    }
}

@Composable
fun StatCard(title: String, value: String, icon: ImageVector, modifier: Modifier = Modifier) {
    Card(modifier = modifier, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(4.dp)) {
        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, null, tint = Color(0xFF1B5E20), modifier = Modifier.size(32.dp))
            Text(title, fontSize = 14.sp, color = Color.Gray)
            Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1B5E20))
        }
    }
}
