// Data array
const data = ${data};

// References
const container = document.getElementById("dataContainer");
const emptyStateMessage = document.getElementById("emptyState");
const template = document.getElementById("cardTemplate");

// Populate the container with data
if (data.length === 0) {
  emptyStateMessage.classList.remove("hidden");
} else {
  data.forEach(item => {
    // Clone the template
    const card = template.content.cloneNode(true);

    // Update the template with data
    const a = card.querySelector(".file");
    a.textContent = item.name;
    a.href = item.link;

    // Append to the container
    container.appendChild(card);
  });
}
