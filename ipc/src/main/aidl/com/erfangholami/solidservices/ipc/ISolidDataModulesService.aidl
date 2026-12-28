package com.erfangholami.solidservices.ipc;

import com.erfangholami.solidservices.ipc.ISolidContactsModule;
import com.erfangholami.solidservices.ipc.ISolidTicketsModule;

/**
 * AIDL IPC contract for Solid data modules. Returns one sub-interface per data module
 * (Contacts and Tickets). Third-party apps normally use the higher-level client SDK rather
 * than binding here directly.
 */
interface ISolidDataModulesService {

    ISolidContactsModule getContactsDataModuleInterface();

    ISolidTicketsModule getTicketsDataModuleInterface();
}
