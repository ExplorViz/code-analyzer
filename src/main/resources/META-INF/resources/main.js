const form = document.getElementById("analysis-form");
const statusBox = document.getElementById("status");
const payloadPreview = document.getElementById("payload-preview");
const submitButton = document.getElementById("run-analysis");
const prefillButton = document.getElementById("prefill-demo");
const clearButton = document.getElementById("clear-form");
const remoteRepoFieldsNodes = document.querySelectorAll(".remote-repo-fields");
const localRepoFieldsNodes = document.querySelectorAll(".local-repo-fields");
const localRepositorySelect = document.getElementById("local-repository-select");
const localBranchSelect = document.getElementById("local-branch-select");
const remoteBranchField = document.querySelector(".remote-branch-field");
const remoteBranchInput = remoteBranchField?.querySelector("input");
const localBranchField = document.querySelector(".local-branch-field");
const singleBranchFields = document.querySelector(".single-branch-fields");
const samplingIntervalField = document.querySelector(".sampling-interval-field");
const socialFields = document.querySelector(".social-fields");
const applicationRowsContainer = document.getElementById("application-rows");
const addApplicationButton = document.getElementById("add-application");

const jsonImportFieldsNodes = document.querySelectorAll(".json-import-fields");
const repoAnalysisOnlyNodes = document.querySelectorAll(".repo-analysis-only");
const jsonLocalPathWrapper = document.getElementById("json-local-path-wrapper");
const jsonFolderPathInput = document.getElementById("json-folder-path");
const selectJsonZipBtn = document.getElementById("select-json-zip-btn");
const jsonZipInput = document.getElementById("json-zip-input");
const selectedJsonZipSummary = document.getElementById("selected-json-zip-summary");

const SAMPLE_VALUES = {
  repoRemoteUrl: "",
  branch: "main",
  includeInAnalysisExpressions: "",
  excludeFromAnalysisExpressions: "",
  startCommit: "",
  endCommit: "",
  landscapeToken: "mytokenvalue",
  fetchEndDate: "",
  socialDataTimeFrameDays: "",
};

const SAMPLE_APPLICATION_ROWS = [
  { name: "default-application-name", root: "" },
  { name: "second-service", root: "services/second" },
];

const DEFAULT_STATUS = "Waiting for input…";
const LOCAL_REPOSITORIES_ENDPOINT = "/api/analysis/local-repositories";
const JSON_IMPORT_PATH_ENDPOINT = "/api/analysis/import-path";
const JSON_IMPORT_UPLOAD_ENDPOINT = "/api/analysis/import-upload";
let localRepositories = [];
let selectedZipFile = null;

function isLocalhost()  {
  const host = window.location.hostname;
  return host === "localhost" || host ==="127.0.0.1" || host === "::1";
}

function isZipFile(file) {
  if (!file) {
    return false;
  }
  const nameMatches = file.name.toLowerCase().endsWith(".zip");
  const typeMatches =
      file.type === "application/zip" ||
      file.type === "application/x-zip-compressed" ||
      file.type === "application/octet-stream" ||
      file.type === "";
  return nameMatches && typeMatches;
}

function updateJsonImportModeUI() {
  if (jsonLocalPathWrapper) {
    jsonLocalPathWrapper.style.display = isLocalhost() ? "flex" : "none";
  }
}

function collectApplications() {
  const rows = document.querySelectorAll("[data-application-row]");
  const applications = [];
  rows.forEach((row) => {
    const name = row.querySelector(".app-name-input")?.value.trim() ?? "";
    const root = row.querySelector(".app-root-input")?.value.trim() ?? "";
    if (name) {
      applications.push({ name, root });
    }
  });
  return applications;
}

function addApplicationRow(name = "", root = "") {
  if (!applicationRowsContainer) {
    return;
  }
  const row = document.createElement("div");
  row.className = "application-row";
  row.dataset.applicationRow = "";

  const nameLabel = document.createElement("label");
  nameLabel.innerHTML = `<span class="label-header">Application name <span class="hint"></span></span>`;
  const nameInput = document.createElement("input");
  nameInput.type = "text";
  nameInput.className = "app-name-input";
  nameInput.placeholder = "e.g. order-service";
  nameInput.value = name;
  nameLabel.appendChild(nameInput);

  const rootLabel = document.createElement("label");
  rootLabel.innerHTML = `<span class="label-header">Application root</span>`;
  const rootInput = document.createElement("input");
  rootInput.type = "text";
  rootInput.className = "app-root-input";
  rootInput.placeholder = "relative to repo root, optional";
  rootInput.value = root;
  rootLabel.appendChild(rootInput);

  const actions = document.createElement("div");
  actions.className = "application-row-actions";
  const removeButton = document.createElement("button");
  removeButton.type = "button";
  removeButton.className = "secondary remove-application";
  removeButton.textContent = "Remove";
  actions.appendChild(removeButton);

  row.appendChild(nameLabel);
  row.appendChild(rootLabel);
  row.appendChild(actions);

  applicationRowsContainer.appendChild(row);

  removeButton.addEventListener("click", () => {
    if (applicationRowsContainer.querySelectorAll("[data-application-row]").length <= 1) {
      setStatus("Keep at least one application row.", "error");
      return;
    }
    row.remove();
    handleInput();
  });

  nameInput.addEventListener("input", handleInput);
  rootInput.addEventListener("input", handleInput);
}

function resetApplicationRows() {
  if (!applicationRowsContainer) {
    return;
  }
  applicationRowsContainer.replaceChildren();
  addApplicationRow("", "");
}

function collectPayload(formData) {
  const repoType = formData.get("repoType");

  if (repoType === "json-import") {
    const localPath = jsonFolderPathInput?.value.trim() || "";
    const useLocalPath = isLocalhost() && localPath.length > 0;

    return {
      mode: useLocalPath ? "local-path" : "upload",
      ...(useLocalPath
        ? { folderPath: localPath }
        : {
            zipFile: selectedZipFile
            ? {
              name: selectedZipFile.name,
              sizeBytes: selectedZipFile.size,
              type: selectedZipFile.type || "application/zip"
              }
            : null,
          }),
    };
  }

  const payload = {};
  for (const [key, value] of formData.entries()) {
    if (!value || key === "repoType" || form.elements[key]?.type === "checkbox") {
      // Checkboxes are mapped to booleans below; their raw value ("on") is not valid JSON input.
      continue;
    }
    payload[key] = value.trim();
  }

  payload.includeDataStructures = formData.get("includeDataStructures") !== null;
  payload.sendToRemote = formData.get("sendToRemote") !== null;
  payload.anonymize = formData.get("anonymize") !== null;
  payload.fetchSocialData = formData.get("fetchSocialData") !== null;
  payload.syncSocialWindow = formData.get("syncSocialWindow") !== null;
  payload.firstParentCommitsOnly = formData.get("firstParentCommitsOnly") !== null;
  payload.analyzeAllBranches = formData.get("analyzeAllBranches") !== null;
  payload.skipCommitsWithoutRelevantFileChanges =
    formData.get("skipCommitsWithoutRelevantFileChanges") !== null;

  //statische Abhängigkeiten
    payload.analyzeImports = formData.get("analyzeImports") !== null;
    payload.analyzeExtends = formData.get("analyzeExtends") !== null;
    payload.analyzeImplements = formData.get("analyzeImplements") !== null;
    payload.analyzeCalls = formData.get("analyzeCalls") !== null;
    payload.analyzeUsesType = formData.get("analyzeUsesType") !== null;
    payload.packageFilter = formData.get("packageFilter") || "";

  if (payload.commitAnalysisLimit) {
    payload.commitAnalysisLimit = parseInt(payload.commitAnalysisLimit);
  }
  // The branch and the commit range only apply to a single-branch analysis
  if (payload.analyzeAllBranches) {
    delete payload.branch;
    delete payload.startCommit;
    delete payload.endCommit;
  }

  // One sampling choice: an interval, or a period
  const commitSampling = payload.commitSampling;
  delete payload.commitSampling;
  const commitSamplingInterval = parseInt(payload.commitSamplingInterval);
  delete payload.commitSamplingInterval;
  if (commitSampling === "INTERVAL") {
    if (commitSamplingInterval > 1) {
      payload.commitSamplingInterval = commitSamplingInterval;
    }
  } else if (commitSampling) {
    payload.commitSamplingPeriod = commitSampling;
  }

  // The social options only apply when social data is fetched
  if (!payload.fetchSocialData) {
    delete payload.fetchEndDate;
    delete payload.socialDataTimeFrameDays;
  }
  if (payload.maxLocForFullAnalysis) {
    payload.maxLocForFullAnalysis = parseInt(payload.maxLocForFullAnalysis);
  }
  if (payload.socialDataTimeFrameDays) {
    payload.socialDataTimeFrameDays = parseInt(payload.socialDataTimeFrameDays);
  }

  const applications = collectApplications();
  if (applications.length > 0) {
    payload.applications = applications;
  }

  return payload;
}

function updatePreview(payload) {
  payloadPreview.textContent = JSON.stringify(payload, null, 2);
}

function setStatus(message = DEFAULT_STATUS, variant = "") {
  statusBox.textContent = message;
  statusBox.className = variant ? `status ${variant}` : "status";
}

async function triggerAnalysis(payload) {
  const response = await fetch("/api/analysis/trigger", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
    },
    body: JSON.stringify(payload),
  });

  const text = await response.text();
  if (!response.ok) {
    throw new Error(text || "Analysis failed");
  }
  return text || "Analysis completed successfully";
}

async function triggerJsonImport(formData) {
  const localPath = jsonFolderPathInput?.value.trim() || "";

  if (isLocalhost() && localPath.length > 0) {
    const response = await fetch(JSON_IMPORT_PATH_ENDPOINT, {
      method: "POST",
      headers: { "Content-Type": "application/json"},
      body: JSON.stringify({ folderPath: localPath }),
    });
    const text = await response.text();
    if (!response.ok) {
      throw new Error(text || "Failed to import JSON files from local path");
    }
    return text || "Imported JSON files from local path successfully";
  }

  if (!selectedZipFile) {
    throw new Error(
        isLocalhost()
          ? "Enter a local folder path or select a select a .zip file"
          : "Select a .zip file to upload."
    );
  }

  const multipart = new FormData();
  multipart.append("file", selectedZipFile, selectedZipFile.name);

  const response = await fetch(JSON_IMPORT_UPLOAD_ENDPOINT, {
    method: "POST",
    body: multipart,
  });
  const text = await response.text();
  if (!response.ok) {
    throw new Error(text || "Failed to upload ZIP file");
  }
  return text || `Uploaded ${selectedZipFile.name} successfully`;
}

function replaceSelectOptions(select, options, placeholder) {
  select.replaceChildren();

  const placeholderOption = document.createElement("option");
  placeholderOption.value = "";
  placeholderOption.textContent = placeholder;
  select.appendChild(placeholderOption);

  options.forEach((optionValue) => {
    const option = document.createElement("option");
    option.value = optionValue;
    option.textContent = optionValue;
    select.appendChild(option);
  });
}

function replaceLocalRepositoryOptions(repositories, placeholder) {
  localRepositorySelect.replaceChildren();

  const placeholderOption = document.createElement("option");
  placeholderOption.value = "";
  placeholderOption.textContent = placeholder;
  localRepositorySelect.appendChild(placeholderOption);

  repositories.forEach((repository) => {
    const option = document.createElement("option");
    option.value = repository.path;
    option.textContent = repository.path;
    localRepositorySelect.appendChild(option);
  });
}

function updateLocalBranchOptions() {
  if (!localBranchSelect) {
    return;
  }

  const selectedRepository = localRepositories.find((repository) => repository.path === localRepositorySelect.value);
  if (!selectedRepository) {
    localBranchSelect.disabled = true;
    replaceSelectOptions(localBranchSelect, [], "Select a repository first");
    return;
  }

  if (selectedRepository.branches.length === 0) {
    localBranchSelect.disabled = true;
    replaceSelectOptions(localBranchSelect, [], "No branches found");
    return;
  }

  replaceSelectOptions(localBranchSelect, selectedRepository.branches, "Use current branch");
  localBranchSelect.disabled = false;
}

async function loadLocalRepositories() {
  if (!localRepositorySelect) {
    return;
  }

  localRepositorySelect.disabled = true;
  replaceLocalRepositoryOptions([], "Loading cloned repositories...");

  try {
    const response = await fetch(LOCAL_REPOSITORIES_ENDPOINT);
    if (!response.ok) {
      throw new Error("Unable to load cloned repositories.");
    }

    localRepositories = await response.json();
    if (localRepositories.length === 0) {
      replaceLocalRepositoryOptions([], "No cloned repositories found");
      updateLocalBranchOptions();
      return;
    }

    replaceLocalRepositoryOptions(localRepositories, "Select a cloned repository");
    localRepositorySelect.disabled = false;
    updateLocalBranchOptions();
  } catch (error) {
    localRepositories = [];
    replaceLocalRepositoryOptions([], error.message);
    updateLocalBranchOptions();
    if (form.elements.repoType.value === "local") {
      setStatus(error.message, "error");
    }
  } finally {
    handleInput();
  }
}

function handleInput() {
  const formData = new FormData(form);
  updatePreview(collectPayload(formData));
}

async function handleSubmit(event) {
  event.preventDefault();
  const formData = new FormData(form);
  const payload = collectPayload(formData);
  updatePreview(payload);

  if (formData.get("repoType") === "json-import") {
    submitButton.disabled = true;
    setStatus("Importing analyzed JSON files...");
    try {
      const message = await triggerJsonImport(formData);
      setStatus(message, "success");
    } catch (error) {
      setStatus(error.message, "error");
    } finally {
      submitButton.disabled = false;
    }
    return;
  }

  if (!payload.repoPath && !payload.repoRemoteUrl) {
    setStatus("Provide either a local repository path or a remote URL.", "error");
    return;
  }

  submitButton.disabled = true;
  setStatus("Triggering analysis…");

  try {
    const message = await triggerAnalysis(payload);
    setStatus(message, "success");
  } catch (error) {
    setStatus(error.message, "error");
  } finally {
    submitButton.disabled = false;
  }
}

function applySample() {
  Object.entries(SAMPLE_VALUES).forEach(([key, value]) => {
    const input = form.elements.namedItem(key);
    if (input) {
      input.value = value;
    }
  });
  form.elements.includeDataStructures.checked = true;
  form.elements.sendToRemote.checked = true;
  form.elements.anonymize.checked = false;
  form.elements.fetchSocialData.checked = false;
  form.elements.syncSocialWindow.checked = true;
  syncAnonymizeState();
  form.elements.firstParentCommitsOnly.checked = true;
  form.elements.analyzeAllBranches.checked = false;
  updateOptionVisibility();

  if (applicationRowsContainer) {
    applicationRowsContainer.replaceChildren();
    SAMPLE_APPLICATION_ROWS.forEach((row) => addApplicationRow(row.name, row.root));
  }

  handleInput();
  setStatus("Sample payload applied.", "success");
}

function resetForm() {
  form.reset();
  syncAnonymizeState();
  updateOptionVisibility();
  resetApplicationRows();
  updateRepoVisibility();
  loadLocalRepositories();
  updatePreview({});
  setStatus();
}

function updateRepoVisibility() {
  const repoType = form.elements.repoType.value;
  const isRemote = repoType === "remote";
  const isLocal = repoType === "local";
  const isJsonImport = repoType === "json-import";

  remoteRepoFieldsNodes.forEach((node) => {
    node.style.display = isRemote ? "grid" : "none";
  });
  localRepoFieldsNodes.forEach((node) => {
    node.style.display = isLocal ? "grid" : "none";
  });
  jsonImportFieldsNodes.forEach((node) => {
    node.style.display = isJsonImport ? "block" : "none";
  });
  repoAnalysisOnlyNodes.forEach((node) => {
    node.style.display = isJsonImport ? "none" : "";
  });
  if (remoteBranchField) {
    remoteBranchField.style.display = isRemote ? "flex" : "none";
  }
  if (localBranchField) {
    localBranchField.style.display = isLocal ? "flex" : "none";
  }
  if (remoteBranchInput) {
    remoteBranchInput.disabled = !isRemote;
  }
  if (localBranchSelect) {
    localBranchSelect.disabled = !isLocal || !localRepositorySelect?.value;
  }

  if (isLocal) {
    updateLocalBranchOptions();
  }
  if (isJsonImport) {
    updateJsonImportModeUI();
  }
}

// Options that only apply to some settings are hidden while they do not
function updateOptionVisibility() {
  if (singleBranchFields) {
    singleBranchFields.style.display = form.elements.analyzeAllBranches.checked ? "none" : "grid";
  }
  if (samplingIntervalField) {
    samplingIntervalField.style.display = form.elements.commitSampling.value === "INTERVAL" ? "flex" : "none";
  }
  if (socialFields) {
    socialFields.style.display = form.elements.fetchSocialData.checked ? "block" : "none";
  }
}

// Social data (issue/PR texts) is never exported anonymized, so the option is locked while active.
function syncAnonymizeState() {
  const anonymize = form.elements.anonymize.checked;
  form.elements.fetchSocialData.disabled = anonymize;
  if (anonymize) {
    form.elements.fetchSocialData.checked = false;
  }
}

form.addEventListener("input", handleInput);
form.addEventListener("change", (e) => {
  if (e.target.name === "anonymize") {
    syncAnonymizeState();
    updateOptionVisibility();
    handleInput();
  } else if (["analyzeAllBranches", "commitSampling", "fetchSocialData"].includes(e.target.name)) {
    updateOptionVisibility();
    handleInput();
  } else if (e.target.name === "repoType") {
    updateRepoVisibility();
    if (e.target.value === "local") {
      loadLocalRepositories();
    }
    handleInput();
  } else if (e.target === localRepositorySelect) {
    updateLocalBranchOptions();
    handleInput();
  }
});
form.addEventListener("submit", handleSubmit);
prefillButton?.addEventListener("click", applySample);
clearButton?.addEventListener("click", resetForm);
addApplicationButton?.addEventListener("click", () => {
  addApplicationRow();
  handleInput();
});

selectJsonZipBtn?.addEventListener("click", () => {
  jsonZipInput?.click();
});

jsonZipInput?.addEventListener("change", () => {
  const file = jsonZipInput.files?.[0] || null;

  if (!file) {
    selectedZipFile = null;
    selectedJsonZipSummary.textContent = "No ZIP file selected";
    handleInput();
    return;
  }

  if (!isZipFile(file)) {
    selectedZipFile = null;
    jsonZipInput.value = "";
    selectedJsonZipSummary.textContent = "Only .zip files are accepted";
    setStatus("Please select a valid .zip file.", "error");
    handleInput();
    return;
  }

  selectedZipFile = file;
  selectedJsonZipSummary.textContent = `${file.name} (${file.size} bytes`;
  setStatus();
  handleInput();
});

jsonFolderPathInput?.addEventListener("input", handleInput);

resetApplicationRows();
updateOptionVisibility();
updatePreview({});
setStatus();
loadLocalRepositories();
