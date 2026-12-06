package com.choueib.facturestock.invoice.service;

import com.choueib.facturestock.invoice.client.TaxClient;
import com.choueib.facturestock.invoice.client.TaxIdValidation;
import com.choueib.facturestock.invoice.domain.Client;
import com.choueib.facturestock.invoice.dto.ClientRequest;
import com.choueib.facturestock.invoice.dto.ClientResponse;
import com.choueib.facturestock.invoice.repository.ClientRepository;
import com.choueib.facturestock.invoice.repository.InvoiceRepository;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ClientService {

    private final ClientRepository clientRepository;
    private final InvoiceRepository invoiceRepository;
    private final TaxClient taxClient;

    public ClientService(ClientRepository clientRepository,
                         InvoiceRepository invoiceRepository,
                         TaxClient taxClient) {
        this.clientRepository = clientRepository;
        this.invoiceRepository = invoiceRepository;
        this.taxClient = taxClient;
    }

    @Transactional(readOnly = true)
    public List<ClientResponse> findAll() {
        return clientRepository.findAll().stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public ClientResponse findById(Long id) {
        return toResponse(requireClient(id));
    }

    public ClientResponse create(ClientRequest request) {
        Client client = new Client();
        apply(client, request);
        return toResponse(clientRepository.save(client));
    }

    public ClientResponse update(Long id, ClientRequest request) {
        Client client = requireClient(id);
        apply(client, request);
        return toResponse(clientRepository.save(client));
    }

    @Transactional
    public void delete(Long id) {
        Client client = requireClient(id);
        if (invoiceRepository.existsByClientId(id)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Client " + id + " is used by an invoice");
        }
        clientRepository.delete(client);
    }

    private Client requireClient(Long id) {
        return clientRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Client " + id + " not found"));
    }

    private void apply(Client client, ClientRequest request) {
        client.setName(request.name());
        client.setEmail(blankToNull(request.email()));
        client.setPhone(blankToNull(request.phone()));
        client.setAddress(blankToNull(request.address()));
        client.setTaxId(validateTaxId(request.taxId()));
    }

    /**
     * A tax id, when present, is validated by the tax-authority partner. If the partner is
     * down the client is accepted (degraded), but an explicit invalid answer is a 400.
     */
    private String validateTaxId(String taxId) {
        if (taxId == null || taxId.isBlank()) {
            return null;
        }
        TaxIdValidation validation = taxClient.validateTaxId(taxId.trim());
        if (!validation.valid()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, validation.message());
        }
        return validation.taxId();
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ClientResponse toResponse(Client client) {
        return new ClientResponse(client.getId(), client.getName(), client.getEmail(),
                client.getPhone(), client.getAddress(), client.getTaxId());
    }
}
