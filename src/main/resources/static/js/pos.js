const cart = new Map();
const money = n => '₹' + Number(n || 0).toFixed(2);
function addItem(button) {
  const id=button.dataset.id, existing=cart.get(id), stock=Number(button.dataset.stock);
  if(existing && existing.quantity>=stock) { showMessage('Only '+stock+' in stock.','error'); return; }
  cart.set(id,{productId:Number(id),name:button.dataset.name,sku:button.dataset.sku,price:Number(button.dataset.price),stock,unit:button.dataset.unit,quantity:existing?existing.quantity+1:1});
  renderCart();
}
function setQty(id,qty) { const item=cart.get(String(id)); if(!item)return; if(qty<=0)cart.delete(String(id)); else if(qty<=item.stock)item.quantity=qty; else showMessage('Only '+item.stock+' in stock.','error'); renderCart(); }
function clearCart(){cart.clear();renderCart();}
function renderCart(){
  const lines=document.getElementById('cartLines');
  document.getElementById('cartCount').textContent=[...cart.values()].reduce((n,x)=>n+x.quantity,0);
  if(!cart.size) lines.innerHTML='<div class="cart-empty">Your basket is empty.<br><small>Add a product to get started.</small></div>';
  else lines.innerHTML=[...cart.values()].map(x=>`<div class="cart-line"><div class="product-symbol">◈</div><div class="cart-item-info"><b>${escapeHtml(x.name)}</b><small>${escapeHtml(x.sku)} · ${money(x.price)} / ${escapeHtml(x.unit)}</small></div><div class="qty-control"><button onclick="setQty('${x.productId}',${x.quantity-1})">−</button><span>${x.quantity}</span><button onclick="setQty('${x.productId}',${x.quantity+1})">＋</button></div><b>${money(x.price*x.quantity)}</b></div>`).join('');
  const subtotal=[...cart.values()].reduce((n,x)=>n+x.price*x.quantity,0),discount=Number(document.getElementById('discount').value||0),tax=Number(document.getElementById('tax').value||0);
  document.getElementById('subtotal').textContent=money(subtotal);document.getElementById('discountView').textContent='−'+money(discount);document.getElementById('taxView').textContent=money(tax);document.getElementById('total').textContent=money(subtotal-discount+tax);
  document.getElementById('checkout').disabled=!cart.size||discount>subtotal;
}
function escapeHtml(s){return s.replace(/[&<>"']/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));}
function showMessage(message,type){const box=document.getElementById('saleMessage');box.innerHTML=`<div class="flash ${type}">${escapeHtml(message)}</div>`;setTimeout(()=>box.innerHTML='',4500);}
async function checkout(){
  if(!cart.size)return;const btn=document.getElementById('checkout');btn.disabled=true;btn.textContent='Processing…';
  try{const response=await fetch('/api/sales',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({items:[...cart.values()].map(x=>({productId:x.productId,quantity:x.quantity})),customerId:document.getElementById('customerId').value||null,discount:Number(document.getElementById('discount').value||0),tax:Number(document.getElementById('tax').value||0),paymentMethod:document.getElementById('payment').value})});const data=await response.json();if(!response.ok)throw new Error(data.error||'Could not complete the sale.');showMessage('Sale complete · '+data.receipt+' · '+money(data.total),'success');cart.clear();renderCart();setTimeout(()=>location.reload(),900);}catch(e){showMessage(e.message,'error');btn.disabled=false;btn.innerHTML='Complete sale <span>→</span>';}}
document.getElementById('discount').addEventListener('input',renderCart);document.getElementById('tax').addEventListener('input',renderCart);
document.getElementById('productSearch').addEventListener('input',e=>{const q=e.target.value.toLowerCase();document.querySelectorAll('.pos-item').forEach(x=>x.hidden=!x.textContent.toLowerCase().includes(q));});
renderCart();
