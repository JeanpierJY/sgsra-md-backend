import 'package:firebase_core/firebase_core.dart';
import 'package:firebase_messaging/firebase_messaging.dart';
import 'package:flutter/foundation.dart';
import '../network/dio_client.dart';
import '../session/session_manager.dart';

@pragma('vm:entry-point')
Future<void> firebaseMessagingBackgroundHandler(RemoteMessage message) async {
  await Firebase.initializeApp();
}

/// Servicio centralizado de notificaciones push externas (Firebase Cloud Messaging).
class PushNotificationService {
  static bool _inicializado = false;

  static Future<void> inicializar() async {
    if (_inicializado || kIsWeb) return;
    try {
      await Firebase.initializeApp();
      FirebaseMessaging.onBackgroundMessage(firebaseMessagingBackgroundHandler);
      FirebaseMessaging.instance.onTokenRefresh.listen((nuevoToken) {
        _enviarTokenAlBackend(nuevoToken);
      });
      _inicializado = true;
    } catch (_) {
      // Si Firebase no pudo inicializar en el dispositivo, la app sigue operando normal.
    }
  }

  /// Solicita permiso de notificaciones (Android 13+) y registra el token FCM en el backend.
  static Future<void> sincronizarToken() async {
    if (!_inicializado || kIsWeb) return;
    try {
      await FirebaseMessaging.instance.requestPermission(
        alert: true,
        badge: true,
        sound: true,
      );
      final token = await FirebaseMessaging.instance.getToken();
      if (token != null && token.isNotEmpty) {
        await _enviarTokenAlBackend(token);
      }
    } catch (_) {}
  }

  static Future<void> _enviarTokenAlBackend(String token) async {
    try {
      final correo = await SessionManager.correo();
      if (correo == null || correo.isEmpty) return;
      await DioClient().dio.put(
        '/notificaciones/token',
        queryParameters: {'correo': correo, 'token': token},
      );
    } catch (_) {}
  }
}
