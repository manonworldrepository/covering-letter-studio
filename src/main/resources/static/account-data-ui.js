(function (root, factory) {
  const api = factory();
  if (typeof module === "object" && module.exports) module.exports = api;
  if (root) root.AccountDataUi = api;
})(typeof globalThis !== "undefined" ? globalThis : this, function () {
  function createAccountDataController({
    adminDataStatus,
    adminWorkspacesList,
    document,
    isAdmin,
    openStoredDocumentViewer,
    requestJson,
    showAdminDocumentDeleteModal
  }) {
    async function loadAdminWorkspaces() {
      if (!isAdmin()) return;
      adminDataStatus.textContent = "Loading account data...";
      adminDataStatus.classList.remove("error");
      adminWorkspacesList.replaceChildren();
      try {
        const accounts = await requestJson("/api/admin/workspaces");
        if (accounts.length === 0) {
          adminDataStatus.textContent = "No allowed user accounts are configured.";
          return;
        }
        adminDataStatus.textContent = "";
        accounts.forEach((account) => {
          const card = document.createElement("section");
          card.className = "admin-workspace-card";
          const heading = document.createElement("h2");
          heading.textContent = account.email;
          card.appendChild(heading);
          [
            { label: "Resumes", documents: account.resumes, endpoint: "resumes" },
            { label: "Supporting documents", documents: account.supportingDocuments, endpoint: "supporting-documents" }
          ].forEach(({ label, documents, endpoint }) => {
            const subheading = document.createElement("h3");
            subheading.textContent = `${label} (${documents.length})`;
            card.appendChild(subheading);
            const fileList = document.createElement("div");
            fileList.className = "admin-workspace-files";
            if (documents.length === 0) {
              const empty = document.createElement("p");
              empty.className = "hint";
              empty.textContent = `No ${label.toLowerCase()} saved.`;
              fileList.appendChild(empty);
            }
            documents.forEach((savedDocument) => {
              const fileEntry = document.createElement("div");
              fileEntry.className = "admin-workspace-file";
              const filename = document.createElement("span");
              filename.className = "admin-workspace-file-name";
              filename.textContent = savedDocument.filename;
              const actions = document.createElement("div");
              actions.className = "admin-workspace-file-actions";
              const preview = document.createElement("button");
              preview.className = "secondary";
              preview.type = "button";
              preview.textContent = "Preview";
              preview.addEventListener("click", () => {
                const url = `/api/admin/${endpoint}/${encodeURIComponent(savedDocument.id)}/view?email=${encodeURIComponent(account.email)}`;
                openStoredDocumentViewer(url);
              });
              const remove = document.createElement("button");
              remove.className = "danger";
              remove.type = "button";
              remove.textContent = "Delete";
              remove.setAttribute("aria-label", `Delete ${savedDocument.filename}`);
              remove.addEventListener("click", () => {
                showAdminDocumentDeleteModal(account.email, endpoint, savedDocument);
              });
              actions.appendChild(preview);
              actions.appendChild(remove);
              fileEntry.appendChild(filename);
              fileEntry.appendChild(actions);
              fileList.appendChild(fileEntry);
            });
            card.appendChild(fileList);
          });
          adminWorkspacesList.appendChild(card);
        });
      } catch (error) {
        adminDataStatus.textContent = error.message || "Could not load account data.";
        adminDataStatus.classList.add("error");
      }
    }

    return { loadAdminWorkspaces };
  }

  return { createAccountDataController };
});