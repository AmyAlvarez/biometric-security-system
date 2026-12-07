-- MySQL dump 10.13  Distrib 8.0.46, for Linux (x86_64)
--
-- Host: localhost    Database: biometric_security_db
-- ------------------------------------------------------
-- Server version	8.0.46-0ubuntu0.24.04.5

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;

--
-- Table structure for table `access_logs`
--

DROP TABLE IF EXISTS `access_logs`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `access_logs` (
  `log_id` int NOT NULL AUTO_INCREMENT,
  `user_id` int DEFAULT NULL,
  `access_result` enum('GRANTED','DENIED','ERROR') NOT NULL,
  `reason` varchar(255) DEFAULT NULL,
  `attempted_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`log_id`),
  KEY `user_id` (`user_id`),
  CONSTRAINT `access_logs_ibfk_1` FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON DELETE SET NULL
) ENGINE=InnoDB AUTO_INCREMENT=40 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `access_logs`
--

LOCK TABLES `access_logs` WRITE;
/*!40000 ALTER TABLE `access_logs` DISABLE KEYS */;
INSERT INTO `access_logs` VALUES (1,NULL,'DENIED','Reported by integration software','2026-12-05 16:12:49'),(2,1,'GRANTED','Reported by integration software','2026-12-05 16:29:18'),(3,1,'GRANTED','Reported by integration software','2026-12-06 01:52:57'),(4,1,'GRANTED','Reported by integration software','2026-12-06 02:05:55'),(5,1,'DENIED','Reported by integration software','2026-12-06 02:06:05'),(6,1,'GRANTED','Reported by integration software','2026-12-06 02:06:15'),(7,1,'DENIED','Reported by integration software','2026-12-06 02:06:25'),(8,1,'GRANTED','Reported by integration software','2026-12-06 02:06:35'),(9,1,'DENIED','Reported by integration software','2026-12-06 02:06:45'),(10,1,'GRANTED','Reported by integration software','2026-12-06 02:06:55'),(11,1,'DENIED','Reported by integration software','2026-12-06 02:07:05'),(12,1,'GRANTED','Reported by integration software','2026-12-06 02:07:15'),(13,1,'DENIED','Reported by integration software','2026-12-06 02:07:25'),(14,1,'GRANTED','Reported by integration software','2026-12-06 02:07:35'),(15,1,'GRANTED','Reported by integration software','2026-12-06 02:17:13'),(16,1,'GRANTED','Reported by integration software','2026-12-06 02:27:06'),(17,1,'GRANTED','Reported by integration software','2026-12-06 02:30:58'),(18,1,'DENIED','Reported by integration software','2026-12-06 02:31:08'),(19,1,'GRANTED','Reported by integration software','2026-12-06 02:31:18'),(20,1,'DENIED','Reported by integration software','2026-12-06 02:31:28'),(21,1,'GRANTED','Reported by integration software','2026-12-06 02:31:38'),(22,1,'DENIED','Reported by integration software','2026-12-06 02:31:51'),(23,1,'GRANTED','Reported by integration software','2026-12-06 02:32:01'),(24,1,'DENIED','Reported by integration software','2026-12-06 02:32:11'),(25,1,'GRANTED','Reported by integration software','2026-12-06 02:32:21'),(26,1,'DENIED','Reported by integration software','2026-12-06 02:32:31'),(27,1,'GRANTED','Reported by integration software','2026-12-06 02:32:41'),(28,NULL,'DENIED','Reported by integration software','2026-12-06 22:09:32'),(29,NULL,'DENIED','Reported by integration software','2026-12-06 22:57:35'),(30,NULL,'DENIED','Reported by integration software','2026-12-06 22:57:36'),(31,NULL,'DENIED','Reported by integration software','2026-12-06 22:57:36'),(32,1,'DENIED','Reported by integration software','2026-12-06 23:22:22'),(33,1,'DENIED','Reported by integration software','2026-12-06 23:22:32'),(34,1,'DENIED','Reported by integration software','2026-12-06 23:22:42'),(35,1,'DENIED','Reported by integration software','2026-12-06 23:22:52'),(36,1,'DENIED','Reported by integration software','2026-12-06 23:23:02'),(37,1,'DENIED','Reported by integration software','2026-12-06 23:23:12'),(38,1,'DENIED','Reported by integration software','2026-12-06 23:23:22'),(39,1,'DENIED','Reported by integration software','2026-12-06 23:23:32');
/*!40000 ALTER TABLE `access_logs` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `device_lock_status`
--

DROP TABLE IF EXISTS `device_lock_status`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `device_lock_status` (
  `device_id` varchar(50) NOT NULL,
  `lock_state` enum('LOCKED','UNLOCKED','UNKNOWN') NOT NULL DEFAULT 'UNKNOWN',
  `reported_at` timestamp NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`device_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `device_lock_status`
--

LOCK TABLES `device_lock_status` WRITE;
/*!40000 ALTER TABLE `device_lock_status` DISABLE KEYS */;
/*!40000 ALTER TABLE `device_lock_status` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `face_profiles`
--

DROP TABLE IF EXISTS `face_profiles`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `face_profiles` (
  `profile_id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `profile_data_path` varchar(255) DEFAULT NULL,
  `enrolled_at` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`profile_id`),
  UNIQUE KEY `user_id` (`user_id`),
  CONSTRAINT `face_profiles_ibfk_1` FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `face_profiles`
--

LOCK TABLES `face_profiles` WRITE;
/*!40000 ALTER TABLE `face_profiles` DISABLE KEYS */;
/*!40000 ALTER TABLE `face_profiles` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `log_access_credentials`
--

DROP TABLE IF EXISTS `log_access_credentials`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `log_access_credentials` (
  `user_id` int NOT NULL,
  `password_hash` varchar(255) NOT NULL,
  `created_at` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  `updated_at` timestamp NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`),
  CONSTRAINT `fk_log_credentials_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `log_access_credentials`
--

LOCK TABLES `log_access_credentials` WRITE;
/*!40000 ALTER TABLE `log_access_credentials` DISABLE KEYS */;
INSERT INTO `log_access_credentials` VALUES (4,'$2a$12$h8WYKMcxcnmoEVpkWN/z/OKLcwzeT9E.X.FOKi.5nSHrAFDvHfkde','2026-12-02 19:32:10','2026-12-02 19:32:10');
/*!40000 ALTER TABLE `log_access_credentials` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `permissions`
--

DROP TABLE IF EXISTS `permissions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `permissions` (
  `permission_id` int NOT NULL AUTO_INCREMENT,
  `permission_name` varchar(50) NOT NULL,
  `description` varchar(255) DEFAULT NULL,
  PRIMARY KEY (`permission_id`),
  UNIQUE KEY `permission_name` (`permission_name`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `permissions`
--

LOCK TABLES `permissions` WRITE;
/*!40000 ALTER TABLE `permissions` DISABLE KEYS */;
INSERT INTO `permissions` VALUES (1,'Basic Access','Access to standard protected areas'),(2,'Restricted Access','Access to restricted areas'),(3,'Administrator','Higher-level security authorization');
/*!40000 ALTER TABLE `permissions` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `user_permissions`
--

DROP TABLE IF EXISTS `user_permissions`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `user_permissions` (
  `user_id` int NOT NULL,
  `permission_id` int NOT NULL,
  `assigned_at` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`,`permission_id`),
  KEY `permission_id` (`permission_id`),
  CONSTRAINT `user_permissions_ibfk_1` FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON DELETE CASCADE,
  CONSTRAINT `user_permissions_ibfk_2` FOREIGN KEY (`permission_id`) REFERENCES `permissions` (`permission_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `user_permissions`
--

LOCK TABLES `user_permissions` WRITE;
/*!40000 ALTER TABLE `user_permissions` DISABLE KEYS */;
INSERT INTO `user_permissions` VALUES (1,1,'2026-11-20 23:25:11'),(2,1,'2026-11-20 23:25:11'),(3,2,'2026-11-20 23:25:11'),(4,3,'2026-11-20 23:25:11'),(5,2,'2026-11-20 23:25:11'),(6,1,'2026-11-20 23:25:11'),(7,1,'2026-12-01 01:19:34'),(8,1,'2026-12-01 01:27:45');
/*!40000 ALTER TABLE `user_permissions` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Table structure for table `users`
--

DROP TABLE IF EXISTS `users`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `users` (
  `user_id` int NOT NULL AUTO_INCREMENT,
  `first_name` varchar(50) NOT NULL,
  `last_name` varchar(50) NOT NULL,
  `email` varchar(100) NOT NULL,
  `employee_id` varchar(30) NOT NULL,
  `is_active` tinyint(1) NOT NULL DEFAULT '1',
  `created_at` timestamp NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `email` (`email`),
  UNIQUE KEY `employee_id` (`employee_id`)
) ENGINE=InnoDB AUTO_INCREMENT=9 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;

--
-- Dumping data for table `users`
--

LOCK TABLES `users` WRITE;
/*!40000 ALTER TABLE `users` DISABLE KEYS */;
INSERT INTO `users` VALUES (1,'John','Smith','jsmith@example.com','EMP001',1,'2026-11-20 23:10:08'),(2,'Alexis','Young','ayoung@example.com','EMP002',1,'2026-11-20 23:10:08'),(3,'Amy','Alvarez','aalvarez@example.com','EMP003',1,'2026-11-20 23:10:08'),(4,'Ryan','Cofer','rcofer@example.com','EMP004',1,'2026-11-20 23:10:08'),(5,'Gustavo','Chazan','gchazan@example.com','EMP005',1,'2026-11-20 23:10:08'),(6,'Equento','Ruch','eruch@example.com','EMP006',1,'2026-11-20 23:10:08'),(7,'Test','Employee','temployee@example.com','EMP007',1,'2026-12-01 01:19:34'),(8,'Sarah','Johnson','sjohnson@example.com','EMP008',1,'2026-12-01 01:27:45');
/*!40000 ALTER TABLE `users` ENABLE KEYS */;
UNLOCK TABLES;

--
-- Dumping routines for database 'biometric_security_db'
--
/*!40103 SET TIME_ZONE=@OLD_TIME_ZONE */;

/*!40101 SET SQL_MODE=@OLD_SQL_MODE */;
/*!40014 SET FOREIGN_KEY_CHECKS=@OLD_FOREIGN_KEY_CHECKS */;
/*!40014 SET UNIQUE_CHECKS=@OLD_UNIQUE_CHECKS */;
/*!40101 SET CHARACTER_SET_CLIENT=@OLD_CHARACTER_SET_CLIENT */;
/*!40101 SET CHARACTER_SET_RESULTS=@OLD_CHARACTER_SET_RESULTS */;
/*!40101 SET COLLATION_CONNECTION=@OLD_COLLATION_CONNECTION */;
/*!40111 SET SQL_NOTES=@OLD_SQL_NOTES */;

-- Dump completed on 2026-12-06 19:27:01
