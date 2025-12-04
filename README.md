# 📡 Sistema de Monitoreo – Cliente / Servidor + Arduino  
### Autor: Dante Durand Morales

---

## 📌 Tabla de Contenidos
- [Introducción](#introducción)
- [Solución](#solución)
- [Desafíos y Soluciones](#desafíos-y-soluciones)
- [Implementación](#implementación)
- [Conclusión](#conclusión)

---

# 🔍 Introducción

En sistemas donde se utilizan sensores —como laboratorios, industrias o prototipos con Arduino— es común que los datos:

- Solo aparezcan en consola  
- No se almacenen  
- No se compartan en tiempo real  
- No generen historial  
- No tengan visualización útil  

Esto limita el análisis, dificulta detectar fallas y no permite una supervisión adecuada.  
Por ello se desarrolla un **Sistema de Monitoreo en Tiempo Real**, combinando software con hardware (Arduino), comunicación por red y almacenamiento de datos.

---

# 🛠️ Solución

Se construyó un **Sistema de Monitoreo Cliente–Servidor**, donde:

---

## 🖥 Servidor
- Recibe los datos enviados por múltiples clientes.  
- Desencripta los mensajes mediante un algoritmo XOR.  
- Interpreta la información en formato JSON.  
- Almacena los valores en una base de datos SQLite.  
- Genera un archivo de log con todos los eventos.  
- Atiende conexiones simultáneas usando hilos independientes.  

---

## 💻 Cliente
- Lee valores (X, Y, Z) provenientes de un Arduino por puerto serial.  
- Muestra los datos en una interfaz gráfica.  
- Envía los valores al servidor en formato JSON y cifrados.  
- Proporciona gráficas, historial y visualizaciones adicionales.  

Con esto se logra monitorear sensores en tiempo real y almacenar toda la información de manera segura y organizada.

---

# 🚧 Desafíos y Soluciones

## 🔸 Reto 1: Comunicación Cliente–Servidor
**Problema:**  
Transmitir datos en tiempo real sin perder información y permitiendo múltiples clientes activos.

**Solución:**  
- Se usaron **Sockets TCP**.  
- Se creó un protocolo simple basado en **JSON**.  
- Se añadió cifrado **XOR**.  
- Cada cliente se maneja en un hilo separado.

---

## 🔸 Reto 2: Lectura confiable desde Arduino
**Problema:**  
Los datos del puerto serial pueden llegar incompletos o corruptos.

**Solución:**  
- Se creó la clase **SerialReader**.  
- Lee el puerto serial continuamente.  
- Valida el formato `(x, y, z)` antes de procesarlo.  
- Descartar lecturas corruptas evita errores en la interfaz y la transmisión.

---

## 🔸 Reto 3: Convertirlo en un archivo ejecutable (.exe)
**Problema:**  
Se solicitó que el sistema completo pudiera ejecutarse sin usar la terminal.

**Solución:**  
- Se creó un archivo `.bat` que inicia primero el Servidor y luego el Cliente.  
- Se utilizó un convertidor de `.bat` a `.exe` para generar un ejecutable final controlado por un solo clic.

---

# 🔧 Implementación

### 🖥 Servidor (Servidor.java)
- Uso de `ServerSocket` para recibir conexiones.  
- Manejo de múltiples clientes mediante **threads**.  
- Desencriptado de mensajes (XOR).  
- Lectura de datos en formato JSON.  
- Registro de eventos en archivo `.log`.  
- Inserción de los valores en base de datos SQLite.

---

### 💻 Cliente (Cliente.java)
- Hilo **SerialReader** para monitorear Arduino.  
- Validación de datos `(x, y, z)`.  
- Actualización en tiempo real de la interfaz.  
- Envío cifrado de datos al servidor mediante sockets TCP.  
- Gráficas e historial para visualizar tendencias.

---

# 🏁 Conclusión

El sistema desarrollado demuestra que es posible integrar:

- Comunicación Cliente–Servidor  
- Manejo de sensores físicos (Arduino)  
- Cifrado y transmisión de datos  
- Almacenamiento persistente  
- Visualización en tiempo real  

El resultado es una herramienta **sólida, confiable y escalable** para monitorear datos desde hardware físico hacia un entorno digital.  
Este sistema permite registrar, visualizar y analizar información de manera continua, clara y segura.

---

