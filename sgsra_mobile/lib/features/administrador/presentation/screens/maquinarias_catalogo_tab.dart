import 'package:flutter/material.dart';
import '../../../../core/constants/app_colors.dart';
import '../../../../core/errors/exceptions.dart';
import '../../../../core/network/dio_client.dart';
import '../../../../core/widgets/imagen_producto.dart';

/// Pestaña de gestión de Maquinarias dentro del Catálogo Maestro del Administrador.
/// Replica la ergonomía de Repuestos (sin stock): búsqueda, filtros por estado,
/// alta, edición de modelo/serie/estado y switch para dar de baja o reactivar.
class MaquinariasCatalogoTab extends StatefulWidget {
  const MaquinariasCatalogoTab({super.key});

  @override
  State<MaquinariasCatalogoTab> createState() => MaquinariasCatalogoTabState();
}

class MaquinariasCatalogoTabState extends State<MaquinariasCatalogoTab> {
  final DioClient _dioClient = DioClient();
  bool _isLoading = true;
  List<Map<String, dynamic>> _maquinarias = [];
  String _busqueda = '';
  String _filtroEstado = 'TODAS';

  static const _estados = [
    'OPERATIVA',
    'EN_MANTENIMIENTO',
    'INOPERATIVA',
    'BAJA',
  ];

  @override
  void initState() {
    super.initState();
    cargar();
  }

  Future<void> cargar() async {
    setState(() => _isLoading = true);
    try {
      final res = await _dioClient.dio.get('/maquinarias');
      final lista = (res.data is List)
          ? (res.data as List)
              .map((e) => Map<String, dynamic>.from(e as Map))
              .toList()
          : <Map<String, dynamic>>[];
      if (!mounted) return;
      setState(() {
        _maquinarias = lista;
        _isLoading = false;
      });
    } catch (e) {
      if (!mounted) return;
      setState(() => _isLoading = false);
      _mostrarMensaje('Error al cargar maquinarias: ${mensajeDeError(e)}',
          esError: true);
    }
  }

  void _mostrarMensaje(String texto, {bool esError = false}) {
    if (!mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(texto),
        backgroundColor: esError ? AppColors.errorRed : AppColors.primaryBlue,
      ),
    );
  }

  Future<void> _cambiarImagen(Map<String, dynamic> item) async {
    final r = await seleccionarYSubirImagen(
        context, '/maquinarias/${item['codMaquinaria']}/imagen');
    if (r != null) cargar();
  }

  Future<void> _cambiarEstadoRapido(
      Map<String, dynamic> item, bool operativa) async {
    final cod = '${item['codMaquinaria']}';
    final anterior = '${item['estadoOperativo'] ?? 'OPERATIVA'}';
    final nuevo = operativa ? 'OPERATIVA' : 'BAJA';
    setState(() => item['estadoOperativo'] = nuevo);
    try {
      await _dioClient.dio
          .put('/maquinarias/$cod/estado', queryParameters: {'estado': nuevo});
      _mostrarMensaje(operativa
          ? 'Maquinaria $cod habilitada (OPERATIVA)'
          : 'Maquinaria $cod dada de BAJA');
    } catch (e) {
      if (mounted) setState(() => item['estadoOperativo'] = anterior);
      _mostrarMensaje('Error al cambiar estado: ${mensajeDeError(e)}',
          esError: true);
    }
  }

  void _abrirModalCrear() {
    final formKey = GlobalKey<FormState>();
    final codCtrl = TextEditingController();
    final modCtrl = TextEditingController();
    final serieCtrl = TextEditingController();
    String estadoSel = 'OPERATIVA';

    showDialog(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setD) => AlertDialog(
          title: const Text('Añadir Maquinaria',
              style: TextStyle(fontWeight: FontWeight.bold)),
          content: SingleChildScrollView(
            child: Form(
              key: formKey,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  TextFormField(
                    controller: codCtrl,
                    textCapitalization: TextCapitalization.characters,
                    decoration: const InputDecoration(
                        labelText: 'Código (Ej. MD-RB-05)'),
                    validator: (v) => (v == null || v.trim().isEmpty)
                        ? 'El código es obligatorio'
                        : null,
                  ),
                  TextFormField(
                    controller: modCtrl,
                    decoration: const InputDecoration(
                        labelText: 'Modelo de Maquinaria'),
                    validator: (v) => (v == null || v.trim().isEmpty)
                        ? 'El modelo es obligatorio'
                        : null,
                  ),
                  TextFormField(
                    controller: serieCtrl,
                    textCapitalization: TextCapitalization.characters,
                    decoration: const InputDecoration(
                        labelText: 'Serie de Fabricante (opcional)'),
                  ),
                  const SizedBox(height: 12),
                  DropdownButtonFormField<String>(
                    value: estadoSel,
                    decoration:
                        const InputDecoration(labelText: 'Estado Operativo'),
                    items: _estados
                        .map((e) => DropdownMenuItem(
                            value: e, child: Text(_etiquetaEstado(e))))
                        .toList(),
                    onChanged: (v) => setD(() => estadoSel = v ?? 'OPERATIVA'),
                  ),
                ],
              ),
            ),
          ),
          actions: [
            TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('Cancelar')),
            ElevatedButton(
              style: ElevatedButton.styleFrom(
                  backgroundColor: AppColors.primaryBlue,
                  foregroundColor: Colors.white),
              onPressed: () async {
                if (!formKey.currentState!.validate()) return;
                Navigator.pop(ctx);
                try {
                  await _dioClient.dio.post('/maquinarias', data: {
                    'codMaquinaria': codCtrl.text.trim().toUpperCase(),
                    'modeloMaquinaria': modCtrl.text.trim(),
                    'serieFabricante': serieCtrl.text.trim(),
                    'estadoOperativo': estadoSel,
                  });
                  _mostrarMensaje('Maquinaria registrada exitosamente');
                  cargar();
                } catch (e) {
                  _mostrarMensaje('Error al registrar: ${mensajeDeError(e)}',
                      esError: true);
                }
              },
              child: const Text('Guardar'),
            ),
          ],
        ),
      ),
    );
  }

  void _abrirModalEditar(Map<String, dynamic> maq) {
    final formKey = GlobalKey<FormState>();
    final modCtrl =
        TextEditingController(text: '${maq['modeloMaquinaria'] ?? ''}');
    final serieCtrl =
        TextEditingController(text: '${maq['serieFabricante'] ?? ''}');
    String estadoSel = _estados.contains(maq['estadoOperativo'])
        ? '${maq['estadoOperativo']}'
        : 'OPERATIVA';

    showDialog(
      context: context,
      builder: (ctx) => StatefulBuilder(
        builder: (ctx, setD) => AlertDialog(
          title: Text('Editar ${maq['codMaquinaria']}',
              style: const TextStyle(fontWeight: FontWeight.bold)),
          content: SingleChildScrollView(
            child: Form(
              key: formKey,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  TextFormField(
                    controller: modCtrl,
                    decoration: const InputDecoration(
                        labelText: 'Modelo de Maquinaria'),
                    validator: (v) => (v == null || v.trim().isEmpty)
                        ? 'El modelo es obligatorio'
                        : null,
                  ),
                  TextFormField(
                    controller: serieCtrl,
                    textCapitalization: TextCapitalization.characters,
                    decoration: const InputDecoration(
                        labelText: 'Serie de Fabricante (opcional)'),
                  ),
                  const SizedBox(height: 12),
                  DropdownButtonFormField<String>(
                    value: estadoSel,
                    decoration:
                        const InputDecoration(labelText: 'Estado Operativo'),
                    items: _estados
                        .map((e) => DropdownMenuItem(
                            value: e, child: Text(_etiquetaEstado(e))))
                        .toList(),
                    onChanged: (v) => setD(() => estadoSel = v ?? 'OPERATIVA'),
                  ),
                ],
              ),
            ),
          ),
          actions: [
            TextButton(
                onPressed: () => Navigator.pop(ctx),
                child: const Text('Cancelar')),
            ElevatedButton(
              style: ElevatedButton.styleFrom(
                  backgroundColor: AppColors.primaryBlue,
                  foregroundColor: Colors.white),
              onPressed: () async {
                if (!formKey.currentState!.validate()) return;
                Navigator.pop(ctx);
                try {
                  await _dioClient.dio
                      .put('/maquinarias/${maq['codMaquinaria']}', data: {
                    'modeloMaquinaria': modCtrl.text.trim(),
                    'serieFabricante': serieCtrl.text.trim(),
                    'estadoOperativo': estadoSel,
                  });
                  _mostrarMensaje('Maquinaria actualizada');
                  cargar();
                } catch (e) {
                  _mostrarMensaje('No se pudo actualizar: ${mensajeDeError(e)}',
                      esError: true);
                }
              },
              child: const Text('Guardar'),
            ),
          ],
        ),
      ),
    );
  }

  static String _etiquetaEstado(String estado) {
    switch (estado) {
      case 'OPERATIVA':
        return 'Operativa';
      case 'EN_MANTENIMIENTO':
        return 'En Mantenimiento';
      case 'INOPERATIVA':
        return 'Inoperativa';
      case 'BAJA':
        return 'Baja';
      default:
        return estado;
    }
  }

  static Color _colorEstado(String estado) {
    switch (estado) {
      case 'OPERATIVA':
        return Colors.green.shade700;
      case 'EN_MANTENIMIENTO':
        return Colors.orange.shade700;
      case 'INOPERATIVA':
      case 'BAJA':
        return AppColors.errorRed;
      default:
        return Colors.grey;
    }
  }

  @override
  Widget build(BuildContext context) {
    final lista = _maquinarias.where((m) {
      final texto =
          '${m['codMaquinaria']} ${m['modeloMaquinaria']} ${m['serieFabricante'] ?? ''}'
              .toLowerCase();
      final coincideTexto = _busqueda.isEmpty || texto.contains(_busqueda);
      final estado = '${m['estadoOperativo'] ?? ''}';
      final coincideEstado =
          _filtroEstado == 'TODAS' || estado == _filtroEstado;
      return coincideTexto && coincideEstado;
    }).toList();

    return Scaffold(
      backgroundColor: AppColors.backgroundGray,
      floatingActionButton: FloatingActionButton.extended(
        heroTag: 'fab-anadir-maquinaria',
        backgroundColor: AppColors.primaryBlue,
        foregroundColor: Colors.white,
        elevation: 4,
        onPressed: _abrirModalCrear,
        icon: const Icon(Icons.add_box_rounded),
        label: const Text('Añadir maquinaria',
            style: TextStyle(fontWeight: FontWeight.bold)),
      ),
      body: Column(
        children: [
          Container(
            color: AppColors.pureWhite,
            padding: const EdgeInsets.fromLTRB(12, 10, 12, 10),
            child: Column(
              children: [
                TextField(
                  decoration: InputDecoration(
                    hintText: 'Buscar maquinaria por código, modelo o serie',
                    prefixIcon: const Icon(Icons.search_rounded),
                    isDense: true,
                    filled: true,
                    fillColor: AppColors.backgroundGray,
                    border: OutlineInputBorder(
                      borderRadius: BorderRadius.circular(12),
                      borderSide: BorderSide.none,
                    ),
                  ),
                  onChanged: (v) =>
                      setState(() => _busqueda = v.trim().toLowerCase()),
                ),
                const SizedBox(height: 8),
                SingleChildScrollView(
                  scrollDirection: Axis.horizontal,
                  child: Row(
                    children: [
                      for (final entry in [
                        ('TODAS', 'Todas (${_maquinarias.length})'),
                        (
                          'OPERATIVA',
                          'Operativas (${_maquinarias.where((m) => m['estadoOperativo'] == 'OPERATIVA').length})'
                        ),
                        (
                          'EN_MANTENIMIENTO',
                          'Mantenimiento (${_maquinarias.where((m) => m['estadoOperativo'] == 'EN_MANTENIMIENTO').length})'
                        ),
                        (
                          'INOPERATIVA',
                          'Inoperativas (${_maquinarias.where((m) => m['estadoOperativo'] == 'INOPERATIVA').length})'
                        ),
                        (
                          'BAJA',
                          'Baja (${_maquinarias.where((m) => m['estadoOperativo'] == 'BAJA').length})'
                        ),
                      ])
                        Padding(
                          padding: const EdgeInsets.only(right: 8),
                          child: ChoiceChip(
                            label: Text(entry.$2),
                            selected: _filtroEstado == entry.$1,
                            selectedColor: AppColors.primaryBlue,
                            labelStyle: TextStyle(
                              color: _filtroEstado == entry.$1
                                  ? Colors.white
                                  : Colors.black87,
                              fontWeight: FontWeight.w600,
                              fontSize: 12,
                            ),
                            onSelected: (_) =>
                                setState(() => _filtroEstado = entry.$1),
                          ),
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
          Expanded(
            child: _isLoading
                ? const Center(
                    child:
                        CircularProgressIndicator(color: AppColors.primaryBlue))
                : lista.isEmpty
                    ? const Center(
                        child: Text('No hay maquinarias que coincidan.'))
                    : ListView.builder(
                        padding: const EdgeInsets.fromLTRB(14, 14, 14, 80),
                        itemCount: lista.length,
                        itemBuilder: (context, index) {
                          final item = lista[index];
                          final estado =
                              '${item['estadoOperativo'] ?? 'OPERATIVA'}';
                          final color = _colorEstado(estado);
                          final activa = estado != 'BAJA';
                          return Card(
                            color: AppColors.pureWhite,
                            elevation: 2,
                            margin: const EdgeInsets.only(bottom: 12),
                            shape: RoundedRectangleBorder(
                                borderRadius: BorderRadius.circular(10)),
                            child: ListTile(
                              leading: GestureDetector(
                                onTap: () => _cambiarImagen(item),
                                child: Stack(
                                  children: [
                                    ImagenProducto(
                                      url: item['imagenUrl']?.toString(),
                                      size: 48,
                                      ampliable: false,
                                      color: color,
                                    ),
                                    Positioned(
                                      right: 0,
                                      bottom: 0,
                                      child: Container(
                                        padding: const EdgeInsets.all(2),
                                        decoration: const BoxDecoration(
                                          color: AppColors.primaryBlue,
                                          shape: BoxShape.circle,
                                        ),
                                        child: const Icon(
                                            Icons.camera_alt_rounded,
                                            size: 11,
                                            color: Colors.white),
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              title: Text(
                                '${item['modeloMaquinaria'] ?? ''}',
                                style: const TextStyle(
                                    fontWeight: FontWeight.bold, fontSize: 14),
                              ),
                              subtitle: Padding(
                                padding: const EdgeInsets.only(top: 4),
                                child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    Text(
                                      'Cód: ${item['codMaquinaria']}${(item['serieFabricante'] ?? '').toString().isNotEmpty ? ' · Serie: ${item['serieFabricante']}' : ''}',
                                      style: const TextStyle(
                                          fontSize: 12, color: Colors.black54),
                                    ),
                                    const SizedBox(height: 4),
                                    Container(
                                      padding: const EdgeInsets.symmetric(
                                          horizontal: 8, vertical: 2),
                                      decoration: BoxDecoration(
                                        color: color.withValues(alpha: 0.12),
                                        borderRadius: BorderRadius.circular(12),
                                      ),
                                      child: Text(
                                        _etiquetaEstado(estado),
                                        style: TextStyle(
                                            color: color,
                                            fontWeight: FontWeight.bold,
                                            fontSize: 11),
                                      ),
                                    ),
                                  ],
                                ),
                              ),
                              trailing: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  IconButton(
                                    icon: const Icon(Icons.edit_outlined,
                                        color: AppColors.primaryBlue),
                                    tooltip: 'Editar maquinaria',
                                    onPressed: () => _abrirModalEditar(item),
                                  ),
                                  Switch(
                                    value: activa,
                                    activeColor: AppColors.primaryBlue,
                                    onChanged: (v) =>
                                        _cambiarEstadoRapido(item, v),
                                  ),
                                ],
                              ),
                            ),
                          );
                        },
                      ),
          ),
        ],
      ),
    );
  }
}
