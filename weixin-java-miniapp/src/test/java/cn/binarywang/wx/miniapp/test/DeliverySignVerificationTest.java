package cn.binarywang.wx.miniapp.test;

import cn.binarywang.wx.miniapp.bean.delivery.AddOrderRequest;
import cn.binarywang.wx.miniapp.bean.delivery.AbnormalConfirmRequest;
import cn.binarywang.wx.miniapp.bean.delivery.CancelOrderRequest;
import cn.binarywang.wx.miniapp.bean.delivery.GetOrderRequest;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import me.chanjar.weixin.common.util.json.WxGsonBuilder;
import org.apache.commons.codec.digest.DigestUtils;
import org.testng.annotations.Test;

import static org.testng.Assert.*;

/**
 * 验证即时配送相关接口签名修复.
 * <p>
 * 修复前的问题：
 * {@code WxMaDeliveryBaseRequest#getDeliverySign()} 方法计算了SHA1签名但未将结果赋值给
 * {@code this.deliverySign} 字段，导致序列化为JSON时 {@code delivery_sign} 为null，
 * 平台签名验证失败。
 * <p>
 * 修复内容（commit 4e06dd60）：
 * 1. {@code getDeliverySign()} 方法将计算结果赋值给 {@code this.deliverySign} 后再返回
 * 2. 服务层方法在序列化请求前先调用 {@code request.getDeliverySign()} 确保签名已计算
 *
 * @see cn.binarywang.wx.miniapp.bean.delivery.base.WxMaDeliveryBaseRequest#getDeliverySign()
 */
public class DeliverySignVerificationTest {

  private static final String SHOP_ID = "test_shop_id";
  private static final String SHOP_ORDER_ID = "test_shop_order_id";
  private static final String APP_SECRET = "test_app_secrect";

  /**
   * 使用官方文档示例数据验证签名计算的正确性.
   * <p>
   * 文档示例：shopid="test_shop_id"，shop_order_id="test_shop_order_id"，AppSecret="test_app_secrect"
   * 预期签名：a93d8d6bae9a9483c1b1d4e8670e7f6226ec94cb
   */
  @Test
  public void testDeliverySignWithDocExample() {
    String expectedSign = "a93d8d6bae9a9483c1b1d4e8670e7f6226ec94cb";

    AddOrderRequest request = new AddOrderRequest();
    request.setShopId(SHOP_ID);
    request.setShopOrderId(SHOP_ORDER_ID);
    request.setAppSecret(APP_SECRET);

    String sign = request.getDeliverySign();
    assertEquals(sign, expectedSign, "签名计算结果应与官方文档示例一致");
  }

  /**
   * 验证修复后 getDeliverySign() 会将签名正确写入 deliverySign 字段，
   * 使得序列化到JSON时 delivery_sign 不为null.
   * <p>
   * 这是本次修复的核心验证：修复前 getDeliverySign() 仅返回签名值但不赋值给字段，
   * 导致JSON中 delivery_sign 为null，平台报签名验证错误。
   */
  @Test
  public void testDeliverySignPresentInJsonAfterGetDeliverySign() {
    AddOrderRequest request = new AddOrderRequest();
    request.setShopId(SHOP_ID);
    request.setShopOrderId(SHOP_ORDER_ID);
    request.setAppSecret(APP_SECRET);

    // 调用 getDeliverySign() —— 修复后该方法会同时给 this.deliverySign 赋值
    request.getDeliverySign();

    String json = WxGsonBuilder.create().toJson(request);
    JsonObject jsonObject = WxGsonBuilder.create().fromJson(json, JsonObject.class);

    assertFalse(jsonObject.get("delivery_sign").isJsonNull(),
      "修复后：调用 getDeliverySign() 后，JSON中 delivery_sign 不应为null");

    String expectedSign = DigestUtils.sha1Hex(SHOP_ID + SHOP_ORDER_ID + APP_SECRET);
    assertEquals(jsonObject.get("delivery_sign").getAsString(), expectedSign,
      "JSON中 delivery_sign 的值应与预期签名一致");
  }

  /**
   * 复现修复前的Bug场景：不调用 getDeliverySign() 直接序列化，delivery_sign 缺失或为null.
   * <p>
   * 修复前的服务层方法（如 addOrder）没有在发送请求前调用 getDeliverySign()，
   * 导致 deliverySign 字段一直为null，JSON中 delivery_sign 缺失，平台签名验证失败。
   */
  @Test
  public void testDeliverySignAbsentWithoutCallingGetDeliverySign() {
    AddOrderRequest request = new AddOrderRequest();
    request.setShopId(SHOP_ID);
    request.setShopOrderId(SHOP_ORDER_ID);
    request.setAppSecret(APP_SECRET);

    // 不调用 getDeliverySign()，模拟修复前服务层直接序列化的场景
    String json = WxGsonBuilder.create().toJson(request);
    JsonObject jsonObject = WxGsonBuilder.create().fromJson(json, JsonObject.class);

    // delivery_sign 字段缺失或为null，这就是修复前导致平台签名验证失败的根因
    boolean signMissing = !jsonObject.has("delivery_sign")
      || jsonObject.get("delivery_sign").isJsonNull();
    assertTrue(signMissing,
      "未调用 getDeliverySign() 时，delivery_sign 应缺失或为null（复现修复前的Bug）");
  }

  /**
   * 验证无 shop_order_id 时签名计算的正确性.
   * <p>
   * 签名规则：如果请求里没有字段 shop_order_id，则 delivery_sign=SHA1(shopid + AppSecret)
   */
  @Test
  public void testDeliverySignWithoutShopOrderId() {
    AddOrderRequest request = new AddOrderRequest();
    request.setShopId(SHOP_ID);
    request.setAppSecret(APP_SECRET);
    // 不设置 shopOrderId

    request.getDeliverySign();

    String json = WxGsonBuilder.create().toJson(request);
    JsonObject jsonObject = WxGsonBuilder.create().fromJson(json, JsonObject.class);

    String expectedSign = DigestUtils.sha1Hex(SHOP_ID + APP_SECRET);
    assertEquals(jsonObject.get("delivery_sign").getAsString(), expectedSign,
      "无 shop_order_id 时，签名应为 SHA1(shopid + AppSecret)");
  }

  /**
   * 验证 GetOrderRequest 的签名同样能正确写入JSON.
   */
  @Test
  public void testGetOrderRequestDeliverySignInJson() {
    GetOrderRequest request = new GetOrderRequest();
    request.setShopId(SHOP_ID);
    request.setShopOrderId(SHOP_ORDER_ID);
    request.setAppSecret(APP_SECRET);

    request.getDeliverySign();

    String json = WxGsonBuilder.create().toJson(request);
    JsonObject jsonObject = WxGsonBuilder.create().fromJson(json, JsonObject.class);

    String expectedSign = DigestUtils.sha1Hex(SHOP_ID + SHOP_ORDER_ID + APP_SECRET);
    assertFalse(jsonObject.get("delivery_sign").isJsonNull(),
      "GetOrderRequest：调用 getDeliverySign() 后，delivery_sign 不应为null");
    assertEquals(jsonObject.get("delivery_sign").getAsString(), expectedSign);
  }

  /**
   * 验证 CancelOrderRequest 的签名同样能正确写入JSON.
   */
  @Test
  public void testCancelOrderRequestDeliverySignInJson() {
    CancelOrderRequest request = new CancelOrderRequest();
    request.setShopId(SHOP_ID);
    request.setShopOrderId(SHOP_ORDER_ID);
    request.setAppSecret(APP_SECRET);

    request.getDeliverySign();

    String json = WxGsonBuilder.create().toJson(request);
    JsonObject jsonObject = WxGsonBuilder.create().fromJson(json, JsonObject.class);

    String expectedSign = DigestUtils.sha1Hex(SHOP_ID + SHOP_ORDER_ID + APP_SECRET);
    assertFalse(jsonObject.get("delivery_sign").isJsonNull(),
      "CancelOrderRequest：调用 getDeliverySign() 后，delivery_sign 不应为null");
    assertEquals(jsonObject.get("delivery_sign").getAsString(), expectedSign);
  }

  /**
   * 验证 AbnormalConfirmRequest 的签名同样能正确写入JSON.
   */
  @Test
  public void testAbnormalConfirmRequestDeliverySignInJson() {
    AbnormalConfirmRequest request = new AbnormalConfirmRequest();
    request.setShopId(SHOP_ID);
    request.setShopOrderId(SHOP_ORDER_ID);
    request.setAppSecret(APP_SECRET);

    request.getDeliverySign();

    String json = WxGsonBuilder.create().toJson(request);
    JsonObject jsonObject = WxGsonBuilder.create().fromJson(json, JsonObject.class);

    String expectedSign = DigestUtils.sha1Hex(SHOP_ID + SHOP_ORDER_ID + APP_SECRET);
    assertFalse(jsonObject.get("delivery_sign").isJsonNull(),
      "AbnormalConfirmRequest：调用 getDeliverySign() 后，delivery_sign 不应为null");
    assertEquals(jsonObject.get("delivery_sign").getAsString(), expectedSign);
  }

  /**
   * 验证 getDeliverySign() 的返回值与JSON中序列化的 delivery_sign 值一致.
   * <p>
   * 修复前：getDeliverySign() 返回正确的签名值，但 this.deliverySign 字段为null，
   * 导致返回值与JSON中的值不一致。
   */
  @Test
  public void testReturnValueMatchesSerializedValue() {
    AddOrderRequest request = new AddOrderRequest();
    request.setShopId(SHOP_ID);
    request.setShopOrderId(SHOP_ORDER_ID);
    request.setAppSecret(APP_SECRET);

    String returnedSign = request.getDeliverySign();

    String json = WxGsonBuilder.create().toJson(request);
    JsonObject jsonObject = WxGsonBuilder.create().fromJson(json, JsonObject.class);
    String serializedSign = jsonObject.get("delivery_sign").getAsString();

    assertEquals(serializedSign, returnedSign,
      "getDeliverySign() 返回值应与JSON序列化后的 delivery_sign 一致");
  }

  /**
   * 验证缺少 shopId 时调用 getDeliverySign() 应抛出异常.
   */
  @Test(expectedExceptions = RuntimeException.class,
    expectedExceptionsMessageRegExp = "shopId or appSecret can not be empty")
  public void testGetDeliverySignThrowsWhenShopIdMissing() {
    AddOrderRequest request = new AddOrderRequest();
    request.setAppSecret(APP_SECRET);
    // shopId 为空
    request.getDeliverySign();
  }

  /**
   * 验证缺少 appSecret 时调用 getDeliverySign() 应抛出异常.
   */
  @Test(expectedExceptions = RuntimeException.class,
    expectedExceptionsMessageRegExp = "shopId or appSecret can not be empty")
  public void testGetDeliverySignThrowsWhenAppSecretMissing() {
    AddOrderRequest request = new AddOrderRequest();
    request.setShopId(SHOP_ID);
    // appSecret 为空
    request.getDeliverySign();
  }
}
